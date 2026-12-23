package com.ruoyi.project.notification.service;

import java.time.Clock;
import java.util.Date;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.project.notification.domain.NotificationChannel;
import com.ruoyi.project.notification.domain.NotificationRecord;
import com.ruoyi.project.notification.domain.NotificationRecordChannel;
import com.ruoyi.project.notification.domain.NotificationReminder;
import com.ruoyi.project.notification.domain.NotificationReminderDelivery;
import com.ruoyi.project.notification.domain.NotificationReminderStatus;
import com.ruoyi.project.notification.domain.NotificationSendResult;
import com.ruoyi.project.notification.mapper.NotificationChannelMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderDeliveryMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderMapper;

/**
 * 已领取提醒投递的事务发送边界。
 *
 * <p>本事务先锁提醒主体，再在持有主体行锁期间调用有界的 SDK 发送并落库结果。
 * 因此确认/取消必须等已经在途的这一次完成或失败后才能提交；它们返回后不会再有该提醒的
 * 已领取投递继续发送。尚未领取的 PENDING 由确认/取消直接作废。</p>
 *
 * <p>领取动作在另一个已提交事务完成（SENDING）。即使本事务提交失败，该行也不会回到
 * PENDING 被自动重发，而是保留 SENDING，随后标记失败或由启动恢复标记结果未知。</p>
 *
 * @author weishanHub
 */
@Service
public class NotificationReminderSendService
{
    private static final long EXPIRE_MILLIS = 60L * 60L * 1000L;

    private final NotificationReminderDeliveryMapper deliveryMapper;

    private final NotificationReminderMapper reminderMapper;

    private final NotificationChannelMapper channelMapper;

    private final NotificationCryptoService cryptoService;

    private final NotificationSenderFactory senderFactory;

    private final NotificationUrlService urlService;

    private final Clock clock;

    public NotificationReminderSendService(NotificationReminderDeliveryMapper deliveryMapper,
            NotificationReminderMapper reminderMapper, NotificationChannelMapper channelMapper,
            NotificationCryptoService cryptoService, NotificationSenderFactory senderFactory,
            NotificationUrlService urlService, @Qualifier("notificationClock") Clock clock)
    {
        this.deliveryMapper = deliveryMapper;
        this.reminderMapper = reminderMapper;
        this.channelMapper = channelMapper;
        this.cryptoService = cryptoService;
        this.senderFactory = senderFactory;
        this.urlService = urlService;
        this.clock = clock;
    }

    /**
     * 处理一条已经被发送线程领取为 SENDING 的投递。锁顺序：提醒主体 → 投递行。
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean sendClaimed(Long deliveryId, String claimToken)
    {
        NotificationReminderDelivery delivery = deliveryMapper.selectDeliveryById(deliveryId);
        if (delivery == null)
        {
            return false;
        }
        NotificationReminder reminder = reminderMapper.selectReminderByIdForUpdate(delivery.getReminderId());
        Date lockedAt = Date.from(clock.instant());
        if (reminder == null)
        {
            return deliveryMapper.markDeliveryFailed(deliveryId, claimToken, "提醒不存在，取消发送", lockedAt) == 1;
        }
        // 编辑保存也持有提醒主体锁；拿到锁后重读投递，确保发送当前轮最新刷新过的内容快照
        delivery = deliveryMapper.selectDeliveryByIdForUpdate(deliveryId);
        if (delivery == null)
        {
            return false;
        }
        if (!NotificationReminderStatus.ACTIVE.equals(reminder.getStatus())
                || !NotificationReminderStatus.ROUND_WAITING.equals(reminder.getRoundState())
                || reminder.getRoundNo() == null || !reminder.getRoundNo().equals(delivery.getRoundNo())
                || (delivery.getAckState() != null && !NotificationReminderStatus.ACK_OPEN.equals(delivery.getAckState())))
        {
            return deliveryMapper.markDeliveryCancelled(deliveryId, claimToken, lockedAt) == 1;
        }

        NotificationChannel channel = channelMapper.selectChannelById(reminder.getChannelId());
        if (channel == null || !"0".equals(channel.getEnabled()))
        {
            return fail(deliveryId, claimToken, "通知渠道已停用或不存在，本次未发送", lockedAt);
        }
        if (StringUtils.isBlank(channel.getSecretCipher()))
        {
            return fail(deliveryId, claimToken, "通知渠道未配置 Secret，本次未发送", lockedAt);
        }
        if (!senderFactory.supports(channel.getProvider()))
        {
            return fail(deliveryId, claimToken, "不支持的通知渠道类型：" + channel.getProvider(), lockedAt);
        }

        NotificationSendResult result;
        try
        {
            // 渠道当前配置是本次投递快照；主体行锁保持到 SDK 返回并提交结果，阻止确认/取消与在途发送交错
            NotificationRecord record = buildRecord(delivery, reminder);
            NotificationRecordChannel snapshot = buildChannel(channel, deliveryId);
            String plainSecret = cryptoService.decrypt(channel.getSecretCipher());
            String token = cryptoService.decrypt(delivery.getTokenCipher());
            String detailUrl = urlService.buildDetailUrl(delivery.getDetailBaseUrl(), token);
            NotificationSender sender = senderFactory.get(channel.getProvider());
            result = sender.send(record, snapshot, plainSecret, detailUrl);
        }
        catch (ServiceException e)
        {
            return fail(deliveryId, claimToken, safe(e.getMessage()), lockedAt);
        }
        catch (RuntimeException e)
        {
            return fail(deliveryId, claimToken, "发送异常，结果未知", lockedAt);
        }
        if (result == null)
        {
            return fail(deliveryId, claimToken, "发送结果为空，结果未知", lockedAt);
        }
        if (!result.isSuccess())
        {
            return fail(deliveryId, claimToken, safe(result.getErrorMessage()), lockedAt);
        }

        Date sentAt = Date.from(clock.instant());
        Date expiresAt = new Date(sentAt.getTime() + EXPIRE_MILLIS);
        if (deliveryMapper.markDeliverySuccess(deliveryId, claimToken, result.getMessageId(), sentAt, expiresAt) != 1)
        {
            return false;
        }
        reminderMapper.updateLastSentAt(reminder.getReminderId(), sentAt, sentAt);
        return true;
    }

    /**
     * 发送事务异常后的补偿落库；若领取令牌已不匹配则不会覆盖真实结果。再次失败由启动恢复兜底。
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean failClaimed(Long deliveryId, String claimToken, String errorMessage)
    {
        NotificationReminderDelivery delivery = deliveryMapper.selectDeliveryById(deliveryId);
        if (delivery == null || reminderMapper.selectReminderByIdForUpdate(delivery.getReminderId()) == null)
        {
            return false;
        }
        return deliveryMapper.markDeliveryFailed(deliveryId, claimToken, safe(errorMessage),
                Date.from(clock.instant())) == 1;
    }

    /**
     * 启动恢复：遗留 SENDING 的结果未知，不能假设失败可重发；下一正常计划周期仍会继续尝试。
     */
    @Transactional(rollbackFor = Exception.class)
    public int recoverUnknownSending(String errorMessage)
    {
        return deliveryMapper.recoverSending(errorMessage, Date.from(clock.instant()));
    }

    private boolean fail(Long deliveryId, String claimToken, String errorMessage, Date now)
    {
        return deliveryMapper.markDeliveryFailed(deliveryId, claimToken, safe(errorMessage), now) == 1;
    }

    private NotificationRecord buildRecord(NotificationReminderDelivery delivery, NotificationReminder reminder)
    {
        NotificationRecord record = new NotificationRecord();
        record.setMessageType("CARD");
        record.setTitle(delivery.getTitleSnapshot() == null ? reminder.getTitle() : delivery.getTitleSnapshot());
        record.setSummary(NotificationReminderDispatchService.CARD_SUMMARY);
        record.setDetail(delivery.getDetailSnapshot() == null ? reminder.getDetail() : delivery.getDetailSnapshot());
        return record;
    }

    private NotificationRecordChannel buildChannel(NotificationChannel channel, Long deliveryId)
    {
        NotificationRecordChannel snapshot = new NotificationRecordChannel();
        snapshot.setChannelId(channel.getChannelId());
        // 复用的发送器只读取渠道内容字段与 AgentID，不读取普通通知的 recordId
        snapshot.setRecordId(deliveryId);
        snapshot.setRouteCode(channel.getRouteCode());
        snapshot.setChannelName(channel.getChannelName());
        snapshot.setProvider(channel.getProvider());
        snapshot.setCorpId(channel.getCorpId());
        snapshot.setAgentId(channel.getAgentId());
        snapshot.setToUser(channel.getToUser());
        snapshot.setSecretCipher(channel.getSecretCipher());
        return snapshot;
    }

    private String safe(String message)
    {
        String value = StringUtils.isBlank(message) ? "发送失败" : message.replace('\r', ' ').replace('\n', ' ').trim();
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
