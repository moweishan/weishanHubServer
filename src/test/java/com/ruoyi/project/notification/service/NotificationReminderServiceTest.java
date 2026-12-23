package com.ruoyi.project.notification.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.project.notification.domain.NotificationAccessContext;
import com.ruoyi.project.notification.domain.NotificationChannel;
import com.ruoyi.project.notification.domain.NotificationDetailResult;
import com.ruoyi.project.notification.domain.NotificationPublicView;
import com.ruoyi.project.notification.domain.NotificationReminder;
import com.ruoyi.project.notification.domain.NotificationReminderCreateRequest;
import com.ruoyi.project.notification.domain.NotificationReminderDelivery;
import com.ruoyi.project.notification.domain.NotificationReminderStatus;
import com.ruoyi.project.notification.domain.NotificationScheduleType;
import com.ruoyi.project.notification.mapper.NotificationChannelMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderDeliveryMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderMapper;
import com.ruoyi.project.notification.mapper.NotificationWorkdayMapper;

/**
 * 重复计划创建、轮次确认、替代/取消只读与公共鉴权。
 */
class NotificationReminderServiceTest
{
    private static final Instant NOW = Instant.parse("2026-12-22T01:00:00Z");

    private static final String WECHAT_UA = "Mozilla/5.0 MicroMessenger/8.0";

    private NotificationReminderMapper reminderMapper;

    private NotificationReminderDeliveryMapper deliveryMapper;

    private NotificationChannelMapper channelMapper;

    private NotificationSenderFactory senderFactory;

    private NotificationCryptoService cryptoService;

    private NotificationUrlService urlService;

    private NotificationReminderService service;

    @BeforeEach
    void setUp()
    {
        reminderMapper = mock(NotificationReminderMapper.class);
        deliveryMapper = mock(NotificationReminderDeliveryMapper.class);
        channelMapper = mock(NotificationChannelMapper.class);
        senderFactory = mock(NotificationSenderFactory.class);
        cryptoService = mock(NotificationCryptoService.class);
        urlService = mock(NotificationUrlService.class);
        NotificationScheduleService schedule = new NotificationScheduleService(mock(NotificationWorkdayMapper.class));
        service = new NotificationReminderService(reminderMapper, deliveryMapper, channelMapper, senderFactory,
                cryptoService, urlService, new NotificationKeyService(), schedule, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void createOnceKeepsAbsoluteFirstTimeAndDefaultsIntervalFive()
    {
        stubCreateDependencies();
        Date first = Date.from(NOW.plusSeconds(600));
        NotificationReminderCreateRequest request = request(7L, "  晚间服药提醒  ", "# 内容\n\n请确认", 0, first);
        request.setIntervalMinutes(null);
        request.setScheduleType(null);

        NotificationReminder created = service.create(request, 42L, "alice");

        assertEquals(99L, created.getReminderId());
        assertEquals(42L, created.getOwnerId());
        assertEquals("晚间服药提醒", created.getTitle());
        assertEquals(5, created.getIntervalMinutes());
        assertEquals(NotificationScheduleType.ONCE, created.getScheduleType());
        assertNull(created.getScheduleTime());
        assertEquals(first, created.getFirstSendAt());
        assertEquals(first, created.getNextSendAt());
        assertEquals(NotificationReminderStatus.ACTIVE, created.getStatus());
        assertEquals(NotificationReminderStatus.ROUND_NONE, created.getRoundState());
        assertEquals(0, created.getRoundNo());
        verify(cryptoService).requireAvailable();
    }

    @Test
    void createRecurringComputesFirstFutureOccurrenceInsteadOfRequiringFirstSendAt()
    {
        stubCreateDependencies();
        NotificationReminderCreateRequest daily = request(7L, "每天喝水", "正文", 5, null);
        daily.setScheduleType("daily");
        daily.setScheduleTime("09:00");
        NotificationReminder created = service.create(daily, 1L, "admin");
        assertEquals(NotificationScheduleType.DAILY, created.getScheduleType());
        assertEquals("09:00", created.getScheduleTime());
        // NOW 为北京时间 09:00 整，严格晚于 now，因此首次是次日 09:00
        assertEquals(Date.from(Instant.parse("2026-12-23T01:00:00Z")), created.getFirstSendAt());
        assertNull(created.getScheduleDays());

        NotificationReminderCreateRequest weekly = request(7L, "每周一四", "正文", 5, null);
        weekly.setScheduleType("WEEKLY");
        weekly.setScheduleTime("10:30");
        weekly.setScheduleDays(1 | 8);
        NotificationReminder w = service.create(weekly, 1L, "admin");
        // 2026-12-22 是周二，下一个周一/四为周四 10:30 北京时间
        assertEquals(Date.from(Instant.parse("2026-12-24T02:30:00Z")), w.getFirstSendAt());
        assertEquals(Integer.valueOf(9), w.getScheduleDays());
    }

    @Test
    void validationRejectsBadScheduleBoundsAndDisabledChannel()
    {
        assertCode(400, () -> service.create(request(7L, "t", "d", 0, Date.from(NOW.plusSeconds(60))), 1L, "a"));
        assertCode(400, () -> service.create(request(7L, "t", "d", 1441, Date.from(NOW.plusSeconds(60))), 1L, "a"));
        assertCode(400, () -> service.create(request(7L, "t", "d", 5, Date.from(NOW)), 1L, "a"));
        NotificationReminderCreateRequest badTime = request(7L, "t", "d", 5, null);
        badTime.setScheduleType("DAILY");
        badTime.setScheduleTime("24:90");
        assertCode(400, () -> service.create(badTime, 1L, "a"));
        NotificationReminderCreateRequest noDays = request(7L, "t", "d", 5, null);
        noDays.setScheduleType("WEEKLY");
        noDays.setScheduleTime("09:00");
        assertCode(400, () -> service.create(noDays, 1L, "a"));
        when(channelMapper.selectChannelById(7L)).thenReturn(channel(7L, "1"));
        assertCode(400, () -> service.create(request(7L, "t", "d", 5, Date.from(NOW.plusSeconds(60))), 1L, "a"));
        verify(urlService, never()).resolveBaseUrl();
    }

    @Test
    void oneTimeConfirmationIsIdempotentTerminalAndUpdatesAllRoundDeliveries()
    {
        NotificationReminder active = reminder(NotificationReminderStatus.ACTIVE, NotificationScheduleType.ONCE);
        NotificationReminderDelivery delivery = sentDelivery(1);
        when(deliveryMapper.selectDeliveryByTokenHash(anyString())).thenReturn(delivery);
        when(reminderMapper.selectReminderById(9L)).thenReturn(active);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(active);
        when(reminderMapper.confirmRound(eq(9L), eq(NotificationReminderStatus.CONFIRMED), any(Date.class),
                eq("WECHAT"), isNull(), isNull(), any(Date.class))).thenReturn(1);
        String token = token('A');
        NotificationAccessContext context = new NotificationAccessContext(false, false, WECHAT_UA);

        NotificationDetailResult confirmed = service.confirmPublic(token, context);
        assertTrue(confirmed.isSuccess());
        NotificationPublicView view = confirmed.getData();
        assertEquals("WECHAT", view.getAccessMode());
        assertEquals(NotificationReminderStatus.ACK_CONFIRMED, view.getReminder().getStatus());
        assertEquals(Date.from(NOW), view.getReminder().getConfirmedAt());
        assertNull(view.getReminder().getCancelledAt());
        verify(reminderMapper).confirmRound(9L, "CONFIRMED", Date.from(NOW), "WECHAT", null, null, Date.from(NOW));
        verify(deliveryMapper).confirmRoundDeliveries(9L, 1, Date.from(NOW), "WECHAT", null);
        verify(deliveryMapper).cancelPendingByReminder(9L, Date.from(NOW));
        assertEquals(NotificationReminderStatus.CONFIRMED, active.getStatus());
        assertEquals(NotificationReminderStatus.ROUND_CONFIRMED, active.getRoundState());

        NotificationDetailResult duplicate = service.confirmPublic(token, context);
        assertTrue(duplicate.isSuccess());
        verify(reminderMapper, times(1)).confirmRound(anyLong(), anyString(), any(Date.class), anyString(),
                any(), any(), any(Date.class));
        verify(deliveryMapper, times(1)).cancelPendingByReminder(9L, Date.from(NOW));
    }

    @Test
    void recurringConfirmationStopsCurrentRoundButKeepsSeriesForNextCalendarOccurrence()
    {
        NotificationReminder active = reminder(NotificationReminderStatus.ACTIVE, NotificationScheduleType.DAILY);
        active.setRoundNo(3);
        active.setRoundScheduledAt(Date.from(NOW));
        NotificationReminderDelivery delivery = sentDelivery(3);
        Date nextDay = Date.from(Instant.parse("2026-12-23T01:00:00Z"));
        when(deliveryMapper.selectDeliveryByTokenHash(anyString())).thenReturn(delivery);
        when(reminderMapper.selectReminderById(9L)).thenReturn(active);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(active);
        when(reminderMapper.confirmRound(eq(9L), eq(NotificationReminderStatus.ACTIVE), any(Date.class),
                eq("LOGIN"), eq("alice"), eq(nextDay), any(Date.class))).thenReturn(1);
        String token = token('B');
        NotificationAccessContext context = new NotificationAccessContext(true, true, "Mozilla/5.0", "alice");

        NotificationDetailResult result = service.confirmPublic(token, context);

        assertTrue(result.isSuccess());
        assertEquals(NotificationReminderStatus.ACK_CONFIRMED, result.getData().getReminder().getStatus());
        assertEquals("LOGIN", result.getData().getAccessMode());
        verify(deliveryMapper).confirmRoundDeliveries(9L, 3, Date.from(NOW), "LOGIN", "alice");
        assertEquals(NotificationReminderStatus.ACTIVE, active.getStatus());
        assertEquals(NotificationReminderStatus.ROUND_CONFIRMED, active.getRoundState());
        assertEquals(nextDay, active.getNextSendAt());
        assertEquals("alice", active.getConfirmedBy());

        // 同一条已确认链接再次提交幂等，不清理也不影响未来计划
        NotificationDetailResult again = service.confirmPublic(token, context);
        assertEquals(NotificationReminderStatus.ACK_CONFIRMED, again.getData().getReminder().getStatus());
        verify(reminderMapper, times(1)).confirmRound(anyLong(), anyString(), any(Date.class), anyString(),
                any(), any(), any(Date.class));
        assertEquals(nextDay, active.getNextSendAt());
    }

    @Test
    void supersededOrCancelledRoundLinksAreReadOnlyAndCannotStopCurrentRound()
    {
        NotificationReminder active = reminder(NotificationReminderStatus.ACTIVE, NotificationScheduleType.DAILY);
        active.setRoundNo(4);
        NotificationReminderDelivery old = sentDelivery(1);
        old.setAckState(NotificationReminderStatus.ACK_OPEN);
        when(deliveryMapper.selectDeliveryByTokenHash(anyString())).thenReturn(old);
        when(reminderMapper.selectReminderById(9L)).thenReturn(active);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(active);
        String token = token('C');
        NotificationAccessContext wx = new NotificationAccessContext(false, false, WECHAT_UA);
        NotificationDetailResult loaded = service.loadPublic(token, wx);
        assertTrue(loaded.isSuccess());
        assertEquals(NotificationReminderStatus.ACK_SUPERSEDED, loaded.getData().getReminder().getStatus());
        ServiceException superseded = assertThrows(ServiceException.class, () -> service.confirmPublic(token, wx));
        assertEquals(409, superseded.getCode());
        assertTrue(superseded.getMessage().contains("替代"));
        verify(reminderMapper, never()).confirmRound(anyLong(), anyString(), any(Date.class), anyString(), any(), any(),
                any(Date.class));

        old.setAckState(NotificationReminderStatus.ACK_SUPERSEDED);
        old.setRoundNo(3);
        NotificationReminder cancelled = reminder(NotificationReminderStatus.CANCELLED, NotificationScheduleType.DAILY);
        when(reminderMapper.selectReminderById(9L)).thenReturn(cancelled);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(cancelled);
        old.setAckState(NotificationReminderStatus.ACK_OPEN);
        NotificationDetailResult readOnly = service.loadPublic(token, wx);
        assertEquals(NotificationReminderStatus.CANCELLED, readOnly.getData().getReminder().getStatus());
        ServiceException err = assertThrows(ServiceException.class, () -> service.confirmPublic(token, wx));
        assertEquals(409, err.getCode());
    }

    @Test
    void oldLinkIsRejectedOnceNextCalendarBoundaryHasArrivedEvenBeforeSchedulerMaterializesNewRound()
    {
        NotificationReminder active = reminder(NotificationReminderStatus.ACTIVE, NotificationScheduleType.DAILY);
        active.setRoundScheduledAt(Date.from(Instant.parse("2026-12-21T01:00:00Z")));
        NotificationReminderDelivery delivery = sentDelivery(1);
        when(deliveryMapper.selectDeliveryByTokenHash(anyString())).thenReturn(delivery);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(active);
        ServiceException error = assertThrows(ServiceException.class,
                () -> service.confirmPublic(token('G'), new NotificationAccessContext(false, false, WECHAT_UA)));
        assertEquals(409, error.getCode());
        assertTrue(error.getMessage().contains("替代"));
        verify(reminderMapper, never()).confirmRound(anyLong(), anyString(), any(Date.class), anyString(), any(), any(),
                any(Date.class));
    }

    @Test
    void ownerOrAdminCanCancelWholeSeriesAndConfirmedOrMissedCannot()
    {
        NotificationReminder active = reminder(NotificationReminderStatus.ACTIVE, NotificationScheduleType.WORKDAYS);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(active);
        when(reminderMapper.cancelReminder(eq(9L), any(Date.class), eq("alice"))).thenReturn(1);
        service.cancel(9L, 42L, "alice", false);
        verify(reminderMapper).cancelReminder(9L, Date.from(NOW), "alice");
        verify(deliveryMapper).cancelPendingByReminder(9L, Date.from(NOW));
        ServiceException forbidden = assertThrows(ServiceException.class,
                () -> service.cancel(9L, 43L, "bob", false));
        assertEquals(403, forbidden.getCode());
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(reminder(NotificationReminderStatus.CONFIRMED,
                NotificationScheduleType.ONCE));
        assertEquals(409, assertThrows(ServiceException.class, () -> service.cancel(9L, 1L, "admin", true)).getCode());
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(reminder(NotificationReminderStatus.MISSED,
                NotificationScheduleType.ONCE));
        assertEquals(409, assertThrows(ServiceException.class, () -> service.cancel(9L, 1L, "admin", true)).getCode());
    }

    @Test
    void expiredWechatWindowRequiresLoginAndQueryPermission()
    {
        NotificationReminder active = reminder(NotificationReminderStatus.ACTIVE, NotificationScheduleType.ONCE);
        NotificationReminderDelivery exactBoundary = sentDelivery(1);
        exactBoundary.setSentAt(Date.from(NOW.minusSeconds(3600)));
        exactBoundary.setExpiresAt(Date.from(NOW));
        when(deliveryMapper.selectDeliveryByTokenHash(anyString())).thenReturn(exactBoundary);
        when(reminderMapper.selectReminderById(9L)).thenReturn(active);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(active);
        String token = token('D');

        assertEquals(401, service.loadPublic(token, new NotificationAccessContext(false, false, WECHAT_UA)).getCode());
        assertCode(401, () -> service.confirmPublic(token, new NotificationAccessContext(false, false, WECHAT_UA)));
        assertEquals(403, service.loadPublic(token, new NotificationAccessContext(true, false, "Mozilla/5.0")).getCode());
        NotificationDetailResult login = service.loadPublic(token,
                new NotificationAccessContext(true, true, "Mozilla/5.0", "alice"));
        assertTrue(login.isSuccess());
        assertEquals("LOGIN", login.getData().getAccessMode());
        assertTrue(login.getData().isExpired());
        verify(reminderMapper, never()).confirmRound(anyLong(), anyString(), any(Date.class), anyString(), any(), any(),
                any(Date.class));
    }

    @Test
    void wechatActiveReadAndListScopeRemainCompatible()
    {
        NotificationReminder active = reminder(NotificationReminderStatus.ACTIVE, NotificationScheduleType.ONCE);
        NotificationReminderDelivery delivery = sentDelivery(1);
        when(deliveryMapper.selectDeliveryByTokenHash(anyString())).thenReturn(delivery);
        when(reminderMapper.selectReminderById(9L)).thenReturn(active);
        NotificationDetailResult loaded = service.loadPublic(token('E'),
                new NotificationAccessContext(false, false, WECHAT_UA));
        assertTrue(loaded.isSuccess());
        assertEquals("WECHAT", loaded.getData().getAccessMode());
        assertEquals("ACTIVE", loaded.getData().getReminder().getStatus());
        assertNotNull(loaded.getData().getSentAt());
        assertFalse(loaded.getData().isExpired());

        NotificationReminder query = new NotificationReminder();
        service.selectReminderList(query, 42L, false);
        verify(reminderMapper).selectReminderList(query, 42L);
        service.selectReminderList(query, 1L, true);
        verify(reminderMapper).selectReminderList(query, null);
    }

    @Test
    void unfilteredListDoesNotDefaultScheduleTypeToOnce()
    {
        NotificationReminder query = new NotificationReminder();
        assertNull(query.getScheduleType(), "新建查询/未保存实体不得预置列表筛选条件");
        query.setScheduleType("   ");
        service.selectReminderList(query, 1L, true);
        assertNull(query.getScheduleType(), "空白筛选应归一为未筛选");
        verify(reminderMapper).selectReminderList(query, null);

        NotificationReminder workdayFilter = new NotificationReminder();
        workdayFilter.setScheduleType("WORKDAYS");
        service.selectReminderList(workdayFilter, 1L, true);
        assertEquals("WORKDAYS", workdayFilter.getScheduleType());
        verify(reminderMapper).selectReminderList(workdayFilter, null);
    }

    private void stubCreateDependencies()
    {
        when(channelMapper.selectChannelById(7L)).thenReturn(channel(7L, "0"));
        when(senderFactory.supports("WECOM_APP")).thenReturn(true);
        when(urlService.resolveBaseUrl()).thenReturn("https://hub.example.com");
        when(reminderMapper.insertReminder(any(NotificationReminder.class))).thenAnswer(invocation -> {
            ((NotificationReminder) invocation.getArgument(0)).setReminderId(99L);
            return 1;
        });
    }

    private void assertCode(int expected, org.junit.jupiter.api.function.Executable executable)
    {
        assertEquals(expected, assertThrows(ServiceException.class, executable).getCode());
    }

    private String token(char c)
    {
        return String.join("", Collections.nCopies(43, String.valueOf(c)));
    }

    private NotificationReminderCreateRequest request(Long channelId, String title, String detail,
            int interval, Date first)
    {
        NotificationReminderCreateRequest request = new NotificationReminderCreateRequest();
        request.setChannelId(channelId);
        request.setTitle(title);
        request.setDetail(detail);
        request.setIntervalMinutes(interval);
        request.setFirstSendAt(first);
        return request;
    }

    private NotificationChannel channel(Long id, String enabled)
    {
        NotificationChannel channel = new NotificationChannel();
        channel.setChannelId(id);
        channel.setChannelName("合成渠道");
        channel.setRouteCode("wxapp");
        channel.setProvider("WECOM_APP");
        channel.setEnabled(enabled);
        channel.setSecretCipher("cipher");
        channel.setToUser("zhangsan|lisi");
        return channel;
    }

    private NotificationReminder reminder(String status, String scheduleType)
    {
        NotificationReminder reminder = new NotificationReminder();
        reminder.setReminderId(9L);
        reminder.setChannelId(7L);
        reminder.setOwnerId(42L);
        reminder.setTitle("定时体检");
        reminder.setDetail("## 请准时体检");
        reminder.setIntervalMinutes(5);
        reminder.setScheduleType(scheduleType);
        reminder.setScheduleTime(NotificationScheduleType.DAILY.equals(scheduleType) ? "09:00" : null);
        reminder.setScheduleDays(null);
        reminder.setStatus(status);
        reminder.setDeliverySeq(3);
        reminder.setRoundNo(1);
        reminder.setRoundState(NotificationReminderStatus.ROUND_WAITING);
        reminder.setRoundScheduledAt(Date.from(NOW.minusSeconds(300)));
        reminder.setFirstSendAt(Date.from(NOW.minusSeconds(86400)));
        reminder.setNextSendAt(Date.from(NOW.plusSeconds(300)));
        if (NotificationReminderStatus.CONFIRMED.equals(status))
        {
            reminder.setRoundState(NotificationReminderStatus.ROUND_CONFIRMED);
            reminder.setConfirmedAt(Date.from(NOW.minusSeconds(3600)));
            reminder.setConfirmedVia("LOGIN");
            reminder.setConfirmedBy("alice");
            reminder.setNextSendAt(null);
        }
        if (NotificationReminderStatus.CANCELLED.equals(status))
        {
            reminder.setCancelledAt(Date.from(NOW.minusSeconds(3600)));
            reminder.setCancelledBy("alice");
            reminder.setNextSendAt(null);
        }
        if (NotificationReminderStatus.MISSED.equals(status))
        {
            reminder.setRoundNo(0);
            reminder.setRoundState(NotificationReminderStatus.ROUND_NONE);
            reminder.setRoundScheduledAt(null);
            reminder.setNextSendAt(null);
        }
        return reminder;
    }

    private NotificationReminderDelivery sentDelivery(int roundNo)
    {
        NotificationReminderDelivery delivery = new NotificationReminderDelivery();
        delivery.setDeliveryId(5L);
        delivery.setReminderId(9L);
        delivery.setRoundNo(roundNo);
        delivery.setStatus("SUCCESS");
        delivery.setAckState(NotificationReminderStatus.ACK_OPEN);
        delivery.setSentAt(Date.from(NOW.minusSeconds(10)));
        delivery.setExpiresAt(Date.from(NOW.plusSeconds(3590)));
        return delivery;
    }
}
