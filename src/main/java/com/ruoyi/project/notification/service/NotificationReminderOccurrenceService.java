package com.ruoyi.project.notification.service;

import java.time.Clock;
import java.util.Date;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.project.notification.config.NotificationProperties;
import com.ruoyi.project.notification.domain.NotificationReminder;
import com.ruoyi.project.notification.domain.NotificationReminderDelivery;
import com.ruoyi.project.notification.domain.NotificationReminderStatus;
import com.ruoyi.project.notification.domain.NotificationScheduleType;
import com.ruoyi.project.notification.mapper.NotificationReminderDeliveryMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderMapper;

/**
 * 提醒计划触发与轮内重复的独立事务。
 *
 * <p>每轮从日历触发时间开始按分钟间隔催办；到了下一次日历计划，新一轮自动替代尚未确认的旧轮。
 * 超过调度宽限的错过计划不生成投递：重复计划跳到未来计划或未来轮内节拍，一次性首次计划标为 MISSED。</p>
 *
 * @author weishanHub
 */
@Service
public class NotificationReminderOccurrenceService
{
    private final NotificationReminderMapper reminderMapper;

    private final NotificationReminderDeliveryMapper deliveryMapper;

    private final NotificationCryptoService cryptoService;

    private final NotificationKeyService keyService;

    private final NotificationScheduleService scheduleService;

    private final NotificationProperties properties;

    private final Clock clock;

    public NotificationReminderOccurrenceService(NotificationReminderMapper reminderMapper,
            NotificationReminderDeliveryMapper deliveryMapper, NotificationCryptoService cryptoService,
            NotificationKeyService keyService, NotificationScheduleService scheduleService,
            NotificationProperties properties, @Qualifier("notificationClock") Clock clock)
    {
        this.reminderMapper = reminderMapper;
        this.deliveryMapper = deliveryMapper;
        this.cryptoService = cryptoService;
        this.keyService = keyService;
        this.scheduleService = scheduleService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * @return 是否实际生成了新的投递记录
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean materializeDue(Long reminderId)
    {
        if (!cryptoService.isAvailable())
        {
            return false;
        }
        Date now = Date.from(clock.instant());
        NotificationReminder reminder = reminderMapper.selectReminderByIdForUpdate(reminderId);
        if (reminder == null || !NotificationReminderStatus.ACTIVE.equals(reminder.getStatus())
                || reminder.getNextSendAt() == null || reminder.getNextSendAt().after(now))
        {
            return false;
        }
        String type = type(reminder);
        boolean recurring = NotificationScheduleType.isRecurring(type);
        long grace = Math.max(0L, properties.getDispatch().getReminderGraceMs());
        if (now.getTime() - reminder.getNextSendAt().getTime() > grace)
        {
            handleMissed(reminder, now, recurring);
            return false;
        }

        String state = reminder.getRoundState() == null ? NotificationReminderStatus.ROUND_NONE
                : reminder.getRoundState();
        int roundNo = reminder.getRoundNo() == null ? 0 : reminder.getRoundNo();
        boolean startNew = !recurring ? NotificationReminderStatus.ROUND_NONE.equals(state)
                : !NotificationReminderStatus.ROUND_WAITING.equals(state);
        if (recurring && NotificationReminderStatus.ROUND_WAITING.equals(state))
        {
            Date boundary = scheduleService.nextAfter(reminder, reminder.getRoundScheduledAt());
            // 轮内下一次催办被钳制在日历边界；到边界即开始新一轮，旧轮未确认的送达将被替代
            if (boundary != null && !reminder.getNextSendAt().before(boundary))
            {
                startNew = true;
            }
        }
        if (startNew)
        {
            roundNo++;
            if (recurring && NotificationReminderStatus.ROUND_WAITING.equals(state))
            {
                deliveryMapper.supersedeOpenBeforeRound(reminderId, roundNo, now);
                deliveryMapper.cancelPendingByReminder(reminderId, now);
            }
            reminder.setRoundNo(roundNo);
            reminder.setRoundState(NotificationReminderStatus.ROUND_WAITING);
            reminder.setRoundScheduledAt(reminder.getNextSendAt());
        }

        int nextSequence = (reminder.getDeliverySeq() == null ? 0 : reminder.getDeliverySeq()) + 1;
        String token = keyService.generateDetailToken();
        NotificationReminderDelivery delivery = new NotificationReminderDelivery();
        delivery.setReminderId(reminderId);
        delivery.setSequenceNo(nextSequence);
        delivery.setRoundNo(roundNo);
        delivery.setScheduledAt(reminder.getNextSendAt());
        delivery.setTokenHash(keyService.sha256Hex(token));
        delivery.setTokenCipher(cryptoService.encrypt(token));
        delivery.setDetailBaseUrl(reminder.getDetailBaseUrl());
        delivery.setTitleSnapshot(reminder.getTitle());
        delivery.setDetailSnapshot(reminder.getDetail());
        delivery.setCreateTime(now);
        delivery.setUpdateTime(now);

        Date nextSendAt = nextDueAfterDelivery(reminder, reminder.getNextSendAt(), recurring);
        if (reminderMapper.advanceOccurrence(reminderId, nextSendAt, nextSequence, roundNo,
                NotificationReminderStatus.ROUND_WAITING, reminder.getRoundScheduledAt(), now) != 1)
        {
            throw new ServiceException("提醒计划推进失败", 409);
        }
        deliveryMapper.insertDelivery(delivery);
        return true;
    }

    private Date nextDueAfterDelivery(NotificationReminder reminder, Date scheduledAt, boolean recurring)
    {
        long step = reminder.getIntervalMinutes().longValue() * 60000L;
        Date nextTick = new Date(Math.addExact(scheduledAt.getTime(), step));
        if (!recurring)
        {
            return nextTick;
        }
        Date boundary = scheduleService.nextAfter(reminder, reminder.getRoundScheduledAt());
        return boundary != null && !nextTick.before(boundary) ? boundary : nextTick;
    }

    /**
     * 错过的计划不补发。重复提醒跳到未来计划或未来轮内节拍；一次性首次计划错过即终态 MISSED。
     */
    private void handleMissed(NotificationReminder reminder, Date now, boolean recurring)
    {
        Long reminderId = reminder.getReminderId();
        String state = reminder.getRoundState() == null ? NotificationReminderStatus.ROUND_NONE
                : reminder.getRoundState();
        if (!recurring)
        {
            if (NotificationReminderStatus.ROUND_WAITING.equals(state))
            {
                Date nextTick = scheduleService.firstTickAfter(reminder.getRoundScheduledAt(),
                        reminder.getIntervalMinutes(), now);
                reminderMapper.rescheduleNext(reminderId, nextTick, NotificationReminderStatus.ROUND_WAITING,
                        reminder.getRoundScheduledAt(), now);
            }
            else
            {
                reminderMapper.markMissed(reminderId, now);
            }
            return;
        }

        if (NotificationReminderStatus.ROUND_WAITING.equals(state))
        {
            Date boundary = scheduleService.nextAfter(reminder, reminder.getRoundScheduledAt());
            if (boundary != null && reminder.getNextSendAt().before(boundary))
            {
                Date nextTick = scheduleService.firstTickAfter(reminder.getRoundScheduledAt(),
                        reminder.getIntervalMinutes(), now);
                if (nextTick.before(boundary))
                {
                    reminderMapper.rescheduleNext(reminderId, nextTick, NotificationReminderStatus.ROUND_WAITING,
                            reminder.getRoundScheduledAt(), now);
                    return;
                }
                if (boundary.after(now))
                {
                    // 当前轮继续有效，但下一次催办被钳制在尚未到来的日历边界
                    reminderMapper.rescheduleNext(reminderId, boundary, NotificationReminderStatus.ROUND_WAITING,
                            reminder.getRoundScheduledAt(), now);
                    return;
                }
            }
            // 重复节拍已跨过日历边界，或边界本身已错过：旧轮立即标为被替代，不启动错过的轮次
            int supersedeBefore = (reminder.getRoundNo() == null ? 0 : reminder.getRoundNo()) + 1;
            deliveryMapper.supersedeOpenBeforeRound(reminderId, supersedeBefore, now);
            deliveryMapper.cancelPendingByReminder(reminderId, now);
            reminderMapper.rescheduleNext(reminderId, scheduleService.nextAfter(reminder, now),
                    NotificationReminderStatus.ROUND_NONE, null, now);
            return;
        }

        // 已确认上一轮或尚未开始，等待的是某次日历触发；错过该次后直接计算下一次未来计划
        reminderMapper.rescheduleNext(reminderId, scheduleService.nextAfter(reminder, now), state,
                reminder.getRoundScheduledAt(), now);
    }

    private String type(NotificationReminder reminder)
    {
        return reminder.getScheduleType() == null ? NotificationScheduleType.ONCE : reminder.getScheduleType();
    }
}
