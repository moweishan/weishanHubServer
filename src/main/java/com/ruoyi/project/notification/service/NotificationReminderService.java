package com.ruoyi.project.notification.service;

import java.time.Clock;
import java.util.Date;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.constant.HttpStatus;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.project.notification.domain.NotificationAccessContext;
import com.ruoyi.project.notification.domain.NotificationChannel;
import com.ruoyi.project.notification.domain.NotificationDetailResult;
import com.ruoyi.project.notification.domain.NotificationPublicView;
import com.ruoyi.project.notification.domain.NotificationReminder;
import com.ruoyi.project.notification.domain.NotificationReminderCreateRequest;
import com.ruoyi.project.notification.domain.NotificationReminderDelivery;
import com.ruoyi.project.notification.domain.NotificationReminderDetail;
import com.ruoyi.project.notification.domain.NotificationReminderEditRequest;
import com.ruoyi.project.notification.domain.NotificationReminderPublicInfo;
import com.ruoyi.project.notification.domain.NotificationReminderStatus;
import com.ruoyi.project.notification.domain.NotificationScheduleType;
import com.ruoyi.project.notification.mapper.NotificationChannelMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderDeliveryMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderMapper;

/**
 * 后台定时提醒的创建、查询、取消，以及公共确认页的读取与确认。
 *
 * <p>一次性提醒确认后终态结束；每天/星期/法定工作日提醒只确认当前轮次，下一次日历计划继续生效。
 * 旧轮未确认就被新轮替代后其送达只读；确认与取消仍按提醒主体行锁与在途发送串行。</p>
 *
 * @author weishanHub
 */
@Service
public class NotificationReminderService
{
    private static final int DELIVERY_HISTORY_LIMIT = 100;

    private final NotificationReminderMapper reminderMapper;

    private final NotificationReminderDeliveryMapper deliveryMapper;

    private final NotificationChannelMapper channelMapper;

    private final NotificationSenderFactory senderFactory;

    private final NotificationCryptoService cryptoService;

    private final NotificationUrlService urlService;

    private final NotificationKeyService keyService;

    private final NotificationScheduleService scheduleService;

    private final Clock clock;

    public NotificationReminderService(NotificationReminderMapper reminderMapper,
            NotificationReminderDeliveryMapper deliveryMapper, NotificationChannelMapper channelMapper,
            NotificationSenderFactory senderFactory, NotificationCryptoService cryptoService,
            NotificationUrlService urlService, NotificationKeyService keyService,
            NotificationScheduleService scheduleService, @Qualifier("notificationClock") Clock clock)
    {
        this.reminderMapper = reminderMapper;
        this.deliveryMapper = deliveryMapper;
        this.channelMapper = channelMapper;
        this.senderFactory = senderFactory;
        this.cryptoService = cryptoService;
        this.urlService = urlService;
        this.keyService = keyService;
        this.scheduleService = scheduleService;
        this.clock = clock;
    }

    @Transactional(rollbackFor = Exception.class)
    public NotificationReminder create(NotificationReminderCreateRequest request, Long ownerId, String username)
    {
        if (request == null || request.getChannelId() == null)
        {
            throw new ServiceException("请选择通知渠道", 400);
        }
        String title = StringUtils.trimToEmpty(request.getTitle());
        if (StringUtils.isBlank(title) || title.length() > 200)
        {
            throw new ServiceException("提醒标题不能为空且不能超过 200 个字符", 400);
        }
        String detail = request.getDetail();
        if (StringUtils.isBlank(detail) || detail.length() > 100000)
        {
            throw new ServiceException("提醒内容不能为空且不能超过 100000 个字符", 400);
        }
        Integer interval = request.getIntervalMinutes() == null ? Integer.valueOf(5) : request.getIntervalMinutes();
        if (interval < 1 || interval > 1440)
        {
            throw new ServiceException("重复间隔必须是 1–1440 分钟的整数", 400);
        }
        String scheduleType = scheduleService.normalizeType(request.getScheduleType());
        String scheduleTime = scheduleService.normalizeScheduleTime(scheduleType, request.getScheduleTime(),
                request.getScheduleDays());
        Integer scheduleDays = NotificationScheduleType.WEEKLY.equals(scheduleType)
                ? request.getScheduleDays() : null;
        Date now = Date.from(clock.instant());
        Date firstSendAt;
        if (NotificationScheduleType.ONCE.equals(scheduleType))
        {
            if (request.getFirstSendAt() == null || !request.getFirstSendAt().after(now))
            {
                throw new ServiceException("首次发送时间必须晚于当前时间", 400);
            }
            firstSendAt = request.getFirstSendAt();
        }
        else
        {
            firstSendAt = scheduleService.firstOccurrence(scheduleType, scheduleTime, scheduleDays, now);
        }

        NotificationChannel channel = channelMapper.selectChannelById(request.getChannelId());
        if (channel == null || !"0".equals(channel.getEnabled()))
        {
            throw new ServiceException("所选通知渠道不存在或已停用", 400);
        }
        if (StringUtils.isBlank(channel.getSecretCipher()))
        {
            throw new ServiceException("所选通知渠道未配置 Secret，不能创建提醒", 400);
        }
        if (!senderFactory.supports(channel.getProvider()))
        {
            throw new ServiceException("不支持的通知渠道类型：" + channel.getProvider(), 400);
        }
        cryptoService.requireAvailable();
        String detailBaseUrl = urlService.resolveBaseUrl();

        NotificationReminder reminder = new NotificationReminder();
        reminder.setChannelId(channel.getChannelId());
        reminder.setChannelName(channel.getChannelName());
        reminder.setChannelRouteCode(channel.getRouteCode());
        reminder.setOwnerId(ownerId);
        reminder.setTitle(title);
        reminder.setDetail(detail);
        reminder.setIntervalMinutes(interval);
        reminder.setScheduleType(scheduleType);
        reminder.setScheduleTime(scheduleTime);
        reminder.setScheduleDays(scheduleDays);
        reminder.setDetailBaseUrl(detailBaseUrl);
        reminder.setFirstSendAt(firstSendAt);
        reminder.setNextSendAt(firstSendAt);
        reminder.setStatus(NotificationReminderStatus.ACTIVE);
        reminder.setRoundNo(0);
        reminder.setRoundState(NotificationReminderStatus.ROUND_NONE);
        reminder.setCreateBy(username);
        reminder.setCreateTime(now);
        reminder.setUpdateBy(username);
        reminder.setUpdateTime(now);
        reminderMapper.insertReminder(reminder);
        if (reminder.getReminderId() == null)
        {
            throw new ServiceException("提醒保存失败", 500);
        }
        return reminder;
    }

    public List<NotificationReminder> selectReminderList(NotificationReminder query, Long actorId, boolean admin)
    {
        NotificationReminder filter = query == null ? new NotificationReminder() : query;
        // 列表查询对象由 Spring 从请求参数绑定；未提交类型筛选时必须保持 null，
        // 不能沿用未保存提醒实体的默认 ONCE，否则会把 DAILY/WORKDAYS/WEEKLY 记录全部过滤掉。
        if (StringUtils.isBlank(filter.getScheduleType()))
        {
            filter.setScheduleType(null);
        }
        return reminderMapper.selectReminderList(filter,
                admin ? null : actorId);
    }

    public NotificationReminderDetail selectReminderDetail(Long reminderId, Long actorId, boolean admin)
    {
        NotificationReminder reminder = reminderMapper.selectReminderById(reminderId);
        if (reminder == null)
        {
            throw new ServiceException("提醒不存在", 404);
        }
        requireOwnerOrAdmin(reminder, actorId, admin);
        NotificationReminderDetail detail = new NotificationReminderDetail();
        detail.setReminder(reminder);
        detail.setDeliveries(deliveryMapper.selectDeliveriesByReminderId(reminderId, DELIVERY_HISTORY_LIMIT));
        return detail;
    }

    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long reminderId, Long actorId, String username, boolean admin)
    {
        NotificationReminder reminder = reminderMapper.selectReminderByIdForUpdate(reminderId);
        if (reminder == null)
        {
            throw new ServiceException("提醒不存在", 404);
        }
        requireOwnerOrAdmin(reminder, actorId, admin);
        if (NotificationReminderStatus.CANCELLED.equals(reminder.getStatus()))
        {
            return;
        }
        if (NotificationReminderStatus.CONFIRMED.equals(reminder.getStatus()))
        {
            throw new ServiceException("提醒已确认，不能取消", 409);
        }
        if (NotificationReminderStatus.MISSED.equals(reminder.getStatus()))
        {
            throw new ServiceException("提醒已错过，无需取消", 409);
        }
        Date now = Date.from(clock.instant());
        if (reminderMapper.cancelReminder(reminderId, now, username) != 1)
        {
            throw new ServiceException("提醒状态已变化，请刷新后重试", 409);
        }
        deliveryMapper.cancelPendingByReminder(reminderId, now);
    }

    /**
     * 编辑进行中重复提醒的计划、次数间隔、渠道和内容，保存即生效。
     *
     * <p>已 SUCCESS/FAILED/CANCELLED 的送达保留旧快照；当前 WAITING 轮次继续，
     * 下一次催办从保存时刻起按新间隔计算，且不晚于新计划的下一次未来日历边界；当前轮
     * 尚未发出的尝试改用新内容快照。CONFIRMED/NONE 状态直接按新计划计算下一次未来触发。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public NotificationReminder updateContent(Long reminderId, NotificationReminderEditRequest request, Long actorId,
            String username, boolean admin)
    {
        NotificationReminder reminder = reminderMapper.selectReminderByIdForUpdate(reminderId);
        if (reminder == null)
        {
            throw new ServiceException("提醒不存在", 404);
        }
        requireOwnerOrAdmin(reminder, actorId, admin);
        String originalType = reminder.getScheduleType() == null ? NotificationScheduleType.ONCE : reminder.getScheduleType();
        if (NotificationScheduleType.ONCE.equals(originalType))
        {
            throw new ServiceException("一次性提醒不支持修改，请重新创建", 409);
        }
        if (!NotificationReminderStatus.ACTIVE.equals(reminder.getStatus()))
        {
            throw new ServiceException("只有进行中的提醒可以修改", 409);
        }
        if (request == null || request.getChannelId() == null)
        {
            throw new ServiceException("请选择通知渠道", 400);
        }
        String title = StringUtils.trimToEmpty(request.getTitle());
        String detail = request.getDetail();
        if (StringUtils.isBlank(title) || title.length() > 200)
        {
            throw new ServiceException("提醒标题不能为空且不能超过 200 个字符", 400);
        }
        if (StringUtils.isBlank(detail) || detail.length() > 100000)
        {
            throw new ServiceException("提醒内容不能为空且不能超过 100000 个字符", 400);
        }
        Integer interval = request.getIntervalMinutes() == null ? Integer.valueOf(5) : request.getIntervalMinutes();
        if (interval < 1 || interval > 1440)
        {
            throw new ServiceException("重复间隔必须是 1–1440 分钟的整数", 400);
        }
        String targetType = scheduleService.normalizeType(request.getScheduleType());
        if (!NotificationScheduleType.isRecurring(targetType))
        {
            throw new ServiceException("重复提醒只能修改为每天、工作日、法定工作日或自定义每周几", 400);
        }
        String scheduleTime = scheduleService.normalizeScheduleTime(targetType, request.getScheduleTime(),
                request.getScheduleDays());
        Integer scheduleDays = NotificationScheduleType.WEEKLY.equals(targetType) ? request.getScheduleDays() : null;
        NotificationChannel channel = channelMapper.selectChannelById(request.getChannelId());
        if (channel == null || !"0".equals(channel.getEnabled()))
        {
            throw new ServiceException("所选通知渠道不存在或已停用", 400);
        }
        if (StringUtils.isBlank(channel.getSecretCipher()))
        {
            throw new ServiceException("所选通知渠道未配置 Secret", 400);
        }
        if (!senderFactory.supports(channel.getProvider()))
        {
            throw new ServiceException("不支持的通知渠道类型：" + channel.getProvider(), 400);
        }
        cryptoService.requireAvailable();

        Date now = Date.from(clock.instant());
        reminder.setChannelId(channel.getChannelId());
        reminder.setChannelName(channel.getChannelName());
        reminder.setChannelRouteCode(channel.getRouteCode());
        reminder.setTitle(title);
        reminder.setDetail(detail);
        reminder.setIntervalMinutes(interval);
        reminder.setScheduleType(targetType);
        reminder.setScheduleTime(scheduleTime);
        reminder.setScheduleDays(scheduleDays);
        String state = reminder.getRoundState() == null ? NotificationReminderStatus.ROUND_NONE : reminder.getRoundState();
        Date next;
        if (NotificationReminderStatus.ROUND_WAITING.equals(state) && reminder.getRoundScheduledAt() != null)
        {
            // 当前轮继续，无需求立即结束；下一次催办取“保存后新间隔”与“新计划下一边界”的较早者
            Date boundary = scheduleService.nextAfter(reminder, now);
            Date candidate = new Date(Math.addExact(now.getTime(), interval.longValue() * 60000L));
            next = candidate.before(boundary) ? candidate : boundary;
        }
        else
        {
            next = scheduleService.nextAfter(reminder, now);
        }
        if (NotificationReminderStatus.ROUND_NONE.equals(state))
        {
            reminder.setFirstSendAt(next);
        }
        reminder.setNextSendAt(next);
        reminder.setUpdateBy(username);
        reminder.setUpdateTime(now);
        if (reminderMapper.updateEditableConfig(reminder) != 1)
        {
            throw new ServiceException("提醒状态已变化，请刷新后重试", 409);
        }
        if (NotificationReminderStatus.ROUND_WAITING.equals(state) && reminder.getRoundNo() != null)
        {
            // 已在途的 SENDING 由发送事务的主体行锁串行；加锁后会重新读取快照再发送
            deliveryMapper.refreshOpenAttemptSnapshots(reminderId, reminder.getRoundNo(), title, detail, now);
        }
        return reminder;
    }

    public NotificationDetailResult loadPublic(String token, NotificationAccessContext context)
    {
        if (!keyService.isDetailTokenFormat(token))
        {
            return NotificationDetailResult.error(HttpStatus.NOT_FOUND, "通知不存在或链接已失效");
        }
        NotificationReminderDelivery delivery = deliveryMapper.selectDeliveryByTokenHash(keyService.sha256Hex(token));
        if (delivery == null)
        {
            return NotificationDetailResult.error(HttpStatus.NOT_FOUND, "通知不存在或链接已失效");
        }
        NotificationReminder reminder = reminderMapper.selectReminderById(delivery.getReminderId());
        if (reminder == null)
        {
            return NotificationDetailResult.error(HttpStatus.NOT_FOUND, "通知不存在或链接已失效");
        }
        Date now = Date.from(clock.instant());
        boolean canLoginView = canLoginView(context);
        boolean wechatView = canWechatView(delivery, context, now);
        if (!canLoginView && !wechatView)
        {
            if (context == null || !context.isAuthenticated())
            {
                return NotificationDetailResult.error(HttpStatus.UNAUTHORIZED, "该链接需要登录后查看");
            }
            return NotificationDetailResult.error(HttpStatus.FORBIDDEN, "没有查看通知详情的权限");
        }
        return NotificationDetailResult.ok(buildPublicView(delivery, reminder, canLoginView ? "LOGIN" : "WECHAT", now));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public NotificationDetailResult confirmPublic(String token, NotificationAccessContext context)
    {
        if (!keyService.isDetailTokenFormat(token))
        {
            throw new ServiceException("通知不存在或链接已失效", 404);
        }
        NotificationReminderDelivery delivery = deliveryMapper.selectDeliveryByTokenHash(keyService.sha256Hex(token));
        if (delivery == null)
        {
            throw new ServiceException("通知不存在或链接已失效", 404);
        }
        // 与取消、调度替代、发送完成使用相同的提醒主体行锁
        NotificationReminder reminder = reminderMapper.selectReminderByIdForUpdate(delivery.getReminderId());
        if (reminder == null)
        {
            throw new ServiceException("通知不存在或链接已失效", 404);
        }
        Date now = Date.from(clock.instant());
        String accessMode;
        if (canLoginView(context))
        {
            accessMode = "LOGIN";
        }
        else if (canWechatView(delivery, context, now))
        {
            accessMode = "WECHAT";
        }
        else if (context == null || !context.isAuthenticated())
        {
            throw new ServiceException("该链接需要登录后查看", HttpStatus.UNAUTHORIZED);
        }
        else
        {
            throw new ServiceException("没有查看通知详情的权限", HttpStatus.FORBIDDEN);
        }

        String effective = effectiveStatus(delivery, reminder);
        if (NotificationReminderStatus.ACK_CONFIRMED.equals(effective))
        {
            return NotificationDetailResult.ok(buildPublicView(delivery, reminder, accessMode, now));
        }
        if (NotificationReminderStatus.ACK_SUPERSEDED.equals(effective))
        {
            throw new ServiceException("该提醒已被新一轮替代，请确认最新收到的提醒", 409);
        }
        if (NotificationReminderStatus.CANCELLED.equals(effective))
        {
            throw new ServiceException("提醒已取消，无需确认", 409);
        }
        if (NotificationReminderStatus.ACK_TEST.equals(effective))
        {
            throw new ServiceException("这是一条测试消息，无需确认", 409);
        }
        if (!NotificationReminderStatus.ACTIVE.equals(effective)
                || reminder.getRoundNo() == null || delivery.getRoundNo() == null
                || !reminder.getRoundNo().equals(delivery.getRoundNo())
                || !NotificationReminderStatus.ROUND_WAITING.equals(reminder.getRoundState())
                || !NotificationReminderStatus.ACK_OPEN.equals(delivery.getAckState()))
        {
            throw new ServiceException("提醒状态已变化，请刷新后重试", 409);
        }

        String confirmedBy = "LOGIN".equals(accessMode) ? context.getUsername() : null;
        String scheduleType = reminder.getScheduleType() == null ? NotificationScheduleType.ONCE
                : reminder.getScheduleType();
        boolean recurring = NotificationScheduleType.isRecurring(scheduleType);
        if (recurring && reminder.getRoundScheduledAt() != null)
        {
            Date boundary = scheduleService.nextAfter(reminder, reminder.getRoundScheduledAt());
            if (boundary != null && !boundary.after(now))
            {
                // 日历边界已经到达但调度线程尚未轮到：旧轮同样视为被替代，不能让旧链接跳过今天的新计划
                throw new ServiceException("该提醒已被新一轮替代，请确认最新收到的提醒", 409);
            }
        }
        Date nextSendAt = recurring ? scheduleService.nextAfter(reminder, now) : null;
        String nextStatus = recurring ? NotificationReminderStatus.ACTIVE : NotificationReminderStatus.CONFIRMED;
        if (reminderMapper.confirmRound(reminder.getReminderId(), nextStatus, now, accessMode, confirmedBy,
                nextSendAt, now) != 1)
        {
            throw new ServiceException("提醒状态已变化，请刷新后重试", 409);
        }
        deliveryMapper.confirmRoundDeliveries(reminder.getReminderId(), delivery.getRoundNo(), now, accessMode,
                confirmedBy);
        deliveryMapper.cancelPendingByReminder(reminder.getReminderId(), now);
        reminder.setStatus(nextStatus);
        reminder.setRoundState(NotificationReminderStatus.ROUND_CONFIRMED);
        reminder.setConfirmedAt(now);
        reminder.setConfirmedVia(accessMode);
        reminder.setConfirmedBy(confirmedBy);
        reminder.setNextSendAt(nextSendAt);
        delivery.setAckState(NotificationReminderStatus.ACK_CONFIRMED);
        delivery.setAckAt(now);
        delivery.setAckVia(accessMode);
        delivery.setAckBy(confirmedBy);
        return NotificationDetailResult.ok(buildPublicView(delivery, reminder, accessMode, now));
    }

    private String effectiveStatus(NotificationReminderDelivery delivery, NotificationReminder reminder)
    {
        if (NotificationReminderStatus.DELIVERY_KIND_TEST.equals(delivery.getDeliveryKind())
                || NotificationReminderStatus.ACK_TEST.equals(delivery.getAckState()))
        {
            return NotificationReminderStatus.ACK_TEST;
        }
        if (NotificationReminderStatus.ACK_SUPERSEDED.equals(delivery.getAckState()))
        {
            return NotificationReminderStatus.ACK_SUPERSEDED;
        }
        if (NotificationReminderStatus.ACK_CONFIRMED.equals(delivery.getAckState()))
        {
            return NotificationReminderStatus.ACK_CONFIRMED;
        }
        if (NotificationReminderStatus.CANCELLED.equals(reminder.getStatus())
                || NotificationReminderStatus.MISSED.equals(reminder.getStatus()))
        {
            return reminder.getStatus();
        }
        if (delivery.getRoundNo() != null && reminder.getRoundNo() != null
                && delivery.getRoundNo() < reminder.getRoundNo())
        {
            return NotificationReminderStatus.ACK_SUPERSEDED;
        }
        return reminder.getStatus();
    }

    private void requireOwnerOrAdmin(NotificationReminder reminder, Long actorId, boolean admin)
    {
        if (!admin && (actorId == null || !actorId.equals(reminder.getOwnerId())))
        {
            throw new ServiceException("无权操作其他用户创建的提醒", 403);
        }
    }

    private boolean canLoginView(NotificationAccessContext context)
    {
        return context != null && context.isAuthenticated() && context.isHasQueryPermission();
    }

    private boolean canWechatView(NotificationReminderDelivery delivery, NotificationAccessContext context, Date now)
    {
        return context != null && NotificationAccessPolicy.isWeChatUserAgent(context.getUserAgent())
                && delivery.getSentAt() != null && delivery.getExpiresAt() != null
                && now.before(delivery.getExpiresAt());
    }

    private NotificationPublicView buildPublicView(NotificationReminderDelivery delivery,
            NotificationReminder reminder, String accessMode, Date now)
    {
        NotificationPublicView view = new NotificationPublicView();
        String effective = effectiveStatus(delivery, reminder);
        view.setTitle(delivery.getTitleSnapshot() == null ? reminder.getTitle() : delivery.getTitleSnapshot());
        view.setSummary(NotificationReminderStatus.ACK_TEST.equals(effective)
                ? NotificationReminderTestSendService.TEST_SUMMARY : NotificationReminderDispatchService.CARD_SUMMARY);
        view.setDetail(delivery.getDetailSnapshot() == null ? reminder.getDetail() : delivery.getDetailSnapshot());
        view.setMessageType("CARD");
        view.setSentAt(delivery.getSentAt());
        view.setExpiresAt(delivery.getExpiresAt());
        view.setServerTime(now);
        view.setExpired(delivery.getSentAt() == null || delivery.getExpiresAt() == null
                || !now.before(delivery.getExpiresAt()));
        view.setAccessMode(accessMode);
        NotificationReminderPublicInfo info = new NotificationReminderPublicInfo();
        info.setStatus(effective);
        info.setIntervalMinutes(reminder.getIntervalMinutes());
        info.setConfirmedAt(NotificationReminderStatus.ACK_CONFIRMED.equals(effective) ? delivery.getAckAt() : null);
        info.setCancelledAt(NotificationReminderStatus.CANCELLED.equals(effective) ? reminder.getCancelledAt() : null);
        view.setReminder(info);
        return view;
    }
}
