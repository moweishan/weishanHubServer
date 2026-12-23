package com.ruoyi.project.notification.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.project.notification.config.NotificationProperties;
import com.ruoyi.project.notification.domain.NotificationChannel;
import com.ruoyi.project.notification.domain.NotificationRecord;
import com.ruoyi.project.notification.domain.NotificationRecordChannel;
import com.ruoyi.project.notification.domain.NotificationReminder;
import com.ruoyi.project.notification.domain.NotificationReminderDelivery;
import com.ruoyi.project.notification.domain.NotificationReminderStatus;
import com.ruoyi.project.notification.domain.NotificationScheduleType;
import com.ruoyi.project.notification.domain.NotificationSendResult;
import com.ruoyi.project.notification.mapper.NotificationChannelMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderDeliveryMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderMapper;
import com.ruoyi.project.notification.mapper.NotificationWorkdayMapper;

/**
 * 重复计划触发、轮次替代、错过不补发、领取发送与主体锁。
 */
class NotificationReminderDispatchTest
{
    /** 北京时间 2026-12-22 09:07:30 */
    private static final Instant NOW = Instant.parse("2026-12-22T01:07:30Z");

    private NotificationReminderMapper reminderMapper;

    private NotificationReminderDeliveryMapper deliveryMapper;

    private NotificationChannelMapper channelMapper;

    private NotificationCryptoService cryptoService;

    private NotificationSenderFactory senderFactory;

    private NotificationSender sender;

    private NotificationUrlService urlService;

    private NotificationProperties properties;

    private NotificationScheduleService scheduleService;

    private NotificationReminderOccurrenceService occurrenceService;

    private NotificationReminderSendService sendService;

    private NotificationReminderDispatchService dispatchService;

    private NotificationReminder reminder;

    private NotificationReminderDelivery delivery;

    private NotificationChannel channel;

    private String lastClaimToken;

    @BeforeEach
    void setUp()
    {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        reminderMapper = mock(NotificationReminderMapper.class);
        deliveryMapper = mock(NotificationReminderDeliveryMapper.class);
        channelMapper = mock(NotificationChannelMapper.class);
        cryptoService = mock(NotificationCryptoService.class);
        senderFactory = mock(NotificationSenderFactory.class);
        sender = mock(NotificationSender.class);
        urlService = mock(NotificationUrlService.class);
        properties = new NotificationProperties();
        scheduleService = new NotificationScheduleService(mock(NotificationWorkdayMapper.class));
        occurrenceService = new NotificationReminderOccurrenceService(reminderMapper, deliveryMapper, cryptoService,
                new NotificationKeyService(), scheduleService, properties, clock);
        sendService = new NotificationReminderSendService(deliveryMapper, reminderMapper, channelMapper,
                cryptoService, senderFactory, urlService, clock);
        TaskExecutor executor = Runnable::run;
        dispatchService = new NotificationReminderDispatchService(deliveryMapper, cryptoService,
                new NotificationKeyService(), sendService, properties, clock, executor);

        reminder = new NotificationReminder();
        reminder.setReminderId(9L);
        reminder.setChannelId(7L);
        reminder.setTitle("定时体检");
        reminder.setDetail("## 请准时体检");
        reminder.setIntervalMinutes(5);
        reminder.setScheduleType(NotificationScheduleType.ONCE);
        reminder.setDetailBaseUrl("https://hub.example.com");
        reminder.setStatus(NotificationReminderStatus.ACTIVE);
        reminder.setDeliverySeq(0);
        reminder.setRoundNo(0);
        reminder.setRoundState(NotificationReminderStatus.ROUND_NONE);
        reminder.setNextSendAt(Date.from(NOW.minusSeconds(5)));

        delivery = new NotificationReminderDelivery();
        delivery.setDeliveryId(5L);
        delivery.setReminderId(9L);
        delivery.setRoundNo(1);
        delivery.setStatus("SENDING");
        delivery.setAckState(NotificationReminderStatus.ACK_OPEN);
        delivery.setTokenCipher("token-cipher");
        delivery.setDetailBaseUrl("https://hub.example.com");

        channel = new NotificationChannel();
        channel.setChannelId(7L);
        channel.setChannelName("合成渠道");
        channel.setRouteCode("wxapp");
        channel.setProvider("WECOM_APP");
        channel.setEnabled("0");
        channel.setCorpId("corp");
        channel.setAgentId(1001);
        channel.setToUser("zhangsan|lisi");
        channel.setSecretCipher("secret-cipher");
    }

    @Test
    void onceDueWithinGraceStartsFirstRoundAndSchedulesNextInRoundTick()
    {
        Date nominal = reminder.getNextSendAt();
        stubMaterialize();
        assertTrue(occurrenceService.materializeDue(9L));

        Date nextTick = new Date(nominal.getTime() + 5 * 60000L);
        verify(reminderMapper).advanceOccurrence(9L, nextTick, 1, 1, NotificationReminderStatus.ROUND_WAITING,
                nominal, Date.from(NOW));
        NotificationReminderDelivery created = capturedDelivery();
        assertEquals(1, created.getRoundNo());
        assertEquals(1, created.getSequenceNo());
        assertEquals(nominal, created.getScheduledAt());
        assertEquals("token-cipher", created.getTokenCipher());
        verify(deliveryMapper, never()).supersedeOpenBeforeRound(any(), any(), any());
    }

    @Test
    void dailyRepeatBeforeNextCalendarBoundaryStaysInSameRound()
    {
        Date roundStart = Date.from(Instant.parse("2026-12-22T01:00:00Z"));
        Date due = Date.from(Instant.parse("2026-12-22T01:07:25Z"));
        reminder.setScheduleType(NotificationScheduleType.DAILY);
        reminder.setScheduleTime("09:00");
        reminder.setRoundNo(1);
        reminder.setRoundState(NotificationReminderStatus.ROUND_WAITING);
        reminder.setRoundScheduledAt(roundStart);
        reminder.setDeliverySeq(2);
        reminder.setNextSendAt(due);
        stubMaterialize();

        assertTrue(occurrenceService.materializeDue(9L));

        verify(reminderMapper).advanceOccurrence(9L, new Date(due.getTime() + 300000L), 3, 1,
                NotificationReminderStatus.ROUND_WAITING, roundStart, Date.from(NOW));
        NotificationReminderDelivery created = capturedDelivery();
        assertEquals(1, created.getRoundNo());
        assertEquals(3, created.getSequenceNo());
        verify(deliveryMapper, never()).supersedeOpenBeforeRound(any(), any(), any());
    }

    @Test
    void dailyBoundaryStartsNewRoundAndSupersedesStillUnconfirmedPreviousRound()
    {
        Date previousStart = Date.from(Instant.parse("2026-12-21T01:07:00Z"));
        Date boundary = Date.from(Instant.parse("2026-12-22T01:07:00Z"));
        reminder.setScheduleType(NotificationScheduleType.DAILY);
        reminder.setScheduleTime("09:07");
        reminder.setRoundNo(1);
        reminder.setRoundState(NotificationReminderStatus.ROUND_WAITING);
        reminder.setRoundScheduledAt(previousStart);
        reminder.setDeliverySeq(4);
        reminder.setNextSendAt(boundary);
        stubMaterialize();

        assertTrue(occurrenceService.materializeDue(9L));

        verify(deliveryMapper).supersedeOpenBeforeRound(9L, 2, Date.from(NOW));
        verify(deliveryMapper).cancelPendingByReminder(9L, Date.from(NOW));
        Date nextTick = new Date(boundary.getTime() + 300000L);
        verify(reminderMapper).advanceOccurrence(9L, nextTick, 5, 2, NotificationReminderStatus.ROUND_WAITING,
                boundary, Date.from(NOW));
        NotificationReminderDelivery created = capturedDelivery();
        assertEquals(2, created.getRoundNo());
        assertEquals(boundary, created.getScheduledAt());
    }

    @Test
    void missedFirstOncePlanIsMarkedMissedAndNeverSent()
    {
        reminder.setNextSendAt(Date.from(NOW.minusSeconds(31)));
        reminderMapperStub();
        when(cryptoService.isAvailable()).thenReturn(true);
        assertFalse(occurrenceService.materializeDue(9L));
        verify(reminderMapper).markMissed(9L, Date.from(NOW));
        verify(reminderMapper, never()).advanceOccurrence(any(), any(), any(), any(), any(), any(), any());
        verify(deliveryMapper, never()).insertDelivery(any());
    }

    @Test
    void missedInRoundTickSkipsWithoutCatchUpToNextFutureTick()
    {
        reminder.setStatus(NotificationReminderStatus.ACTIVE);
        reminder.setRoundNo(1);
        reminder.setRoundState(NotificationReminderStatus.ROUND_WAITING);
        reminder.setRoundScheduledAt(Date.from(Instant.parse("2026-12-22T01:00:00Z")));
        reminder.setNextSendAt(Date.from(Instant.parse("2026-12-22T01:05:00Z")));
        reminderMapperStub();
        when(cryptoService.isAvailable()).thenReturn(true);
        Date expectedNext = Date.from(Instant.parse("2026-12-22T01:10:00Z"));
        assertFalse(occurrenceService.materializeDue(9L));
        verify(reminderMapper).rescheduleNext(9L, expectedNext, NotificationReminderStatus.ROUND_WAITING,
                reminder.getRoundScheduledAt(), Date.from(NOW));
        verify(deliveryMapper, never()).insertDelivery(any());
    }

    @Test
    void missedCalendarOccurrenceSkipsToNextFutureValidDay()
    {
        reminder.setScheduleType(NotificationScheduleType.DAILY);
        reminder.setScheduleTime("09:00");
        reminder.setRoundNo(1);
        reminder.setRoundState(NotificationReminderStatus.ROUND_CONFIRMED);
        reminder.setRoundScheduledAt(Date.from(Instant.parse("2026-12-21T01:00:00Z")));
        reminder.setNextSendAt(Date.from(Instant.parse("2026-12-22T01:00:00Z")));
        reminderMapperStub();
        when(cryptoService.isAvailable()).thenReturn(true);
        Date tomorrow = Date.from(Instant.parse("2026-12-23T01:00:00Z"));
        assertFalse(occurrenceService.materializeDue(9L));
        verify(reminderMapper).rescheduleNext(9L, tomorrow, NotificationReminderStatus.ROUND_CONFIRMED,
                reminder.getRoundScheduledAt(), Date.from(NOW));
        verify(deliveryMapper, never()).insertDelivery(any());
    }

    @Test
    void missedRecurringBoundarySupersedesOldOpenRoundWithoutStartingStaleRound()
    {
        reminder.setScheduleType(NotificationScheduleType.DAILY);
        reminder.setScheduleTime("09:06");
        reminder.setRoundNo(1);
        reminder.setRoundState(NotificationReminderStatus.ROUND_WAITING);
        reminder.setRoundScheduledAt(Date.from(Instant.parse("2026-12-21T01:06:00Z")));
        reminder.setNextSendAt(Date.from(Instant.parse("2026-12-22T01:06:00Z")));
        reminderMapperStub();
        when(cryptoService.isAvailable()).thenReturn(true);
        Date tomorrow = Date.from(Instant.parse("2026-12-23T01:06:00Z"));
        assertFalse(occurrenceService.materializeDue(9L));
        verify(deliveryMapper).supersedeOpenBeforeRound(9L, 2, Date.from(NOW));
        verify(deliveryMapper).cancelPendingByReminder(9L, Date.from(NOW));
        verify(reminderMapper).rescheduleNext(9L, tomorrow, NotificationReminderStatus.ROUND_NONE, null,
                Date.from(NOW));
        verify(deliveryMapper, never()).insertDelivery(any());
    }

    @Test
    void claimedDeliveryIsSentUnderReminderRowLockAndSuccessCompletesInSameTransaction() throws Exception
    {
        NotificationReminder active = activeSendingReminder();
        stubClaim(active);
        when(cryptoService.decrypt("secret-cipher")).thenReturn("plain-secret");
        when(cryptoService.decrypt("token-cipher")).thenReturn("token");
        when(urlService.buildDetailUrl("https://hub.example.com", "token"))
                .thenReturn("https://hub.example.com/notification/detail/token");
        when(sender.send(any(), any(), anyString(), anyString())).thenReturn(NotificationSendResult.success("msg-1"));
        when(deliveryMapper.markDeliverySuccess(eq(5L), anyString(), eq("msg-1"), any(Date.class), any(Date.class)))
                .thenReturn(1);

        dispatchService.dispatchDelivery(5L);

        ArgumentCaptor<NotificationRecord> record = ArgumentCaptor.forClass(NotificationRecord.class);
        ArgumentCaptor<NotificationRecordChannel> sentChannel = ArgumentCaptor.forClass(NotificationRecordChannel.class);
        verify(sender).send(record.capture(), sentChannel.capture(), eq("plain-secret"),
                eq("https://hub.example.com/notification/detail/token"));
        assertEquals("CARD", record.getValue().getMessageType());
        assertEquals("定时体检", record.getValue().getTitle());
        assertEquals(NotificationReminderDispatchService.CARD_SUMMARY, record.getValue().getSummary());
        assertEquals("zhangsan|lisi", sentChannel.getValue().getToUser());
        verify(deliveryMapper).markDeliverySuccess(5L, lastClaimToken, "msg-1", Date.from(NOW),
                Date.from(NOW.plusSeconds(3600)));
        verify(reminderMapper).updateLastSentAt(9L, Date.from(NOW), Date.from(NOW));
        verify(reminderMapper).selectReminderByIdForUpdate(9L);
        assertTrue(NotificationReminderSendService.class
                .getMethod("sendClaimed", Long.class, String.class).isAnnotationPresent(Transactional.class));
    }

    @Test
    void claimedDeliverySendsRefreshedSnapshotInsteadOfEditedReminderLiveContent()
    {
        NotificationReminder active = activeSendingReminder();
        stubClaim(active);
        delivery.setTitleSnapshot("编辑后的新标题");
        delivery.setDetailSnapshot("## 编辑后的新正文");
        reminder.setTitle("另一个更新的草稿标题");
        reminder.setDetail("## 不应直接取主体当前正文");
        when(cryptoService.decrypt("secret-cipher")).thenReturn("plain-secret");
        when(cryptoService.decrypt("token-cipher")).thenReturn("token");
        when(urlService.buildDetailUrl("https://hub.example.com", "token"))
                .thenReturn("https://hub.example.com/notification/detail/token");
        when(sender.send(any(), any(), anyString(), anyString())).thenReturn(NotificationSendResult.success("msg-2"));
        when(deliveryMapper.markDeliverySuccess(eq(5L), anyString(), eq("msg-2"), any(Date.class), any(Date.class)))
                .thenReturn(1);

        dispatchService.dispatchDelivery(5L);

        ArgumentCaptor<NotificationRecord> record = ArgumentCaptor.forClass(NotificationRecord.class);
        verify(sender).send(record.capture(), any(), eq("plain-secret"),
                eq("https://hub.example.com/notification/detail/token"));
        assertEquals("编辑后的新标题", record.getValue().getTitle());
        assertEquals("## 编辑后的新正文", record.getValue().getDetail());
        verify(deliveryMapper).selectDeliveryByIdForUpdate(5L);
    }

    @Test
    void platformFailureOnlyFailsCurrentDeliveryAndKeepsSeriesActive()
    {
        NotificationReminder active = activeSendingReminder();
        stubClaim(active);
        when(cryptoService.decrypt("secret-cipher")).thenReturn("plain-secret");
        when(cryptoService.decrypt("token-cipher")).thenReturn("token");
        when(urlService.buildDetailUrl(anyString(), anyString())).thenReturn("https://hub.example.com/notification/detail/token");
        when(sender.send(any(), any(), anyString(), anyString())).thenReturn(NotificationSendResult.failure("平台拒绝"));
        when(deliveryMapper.markDeliveryFailed(eq(5L), anyString(), eq("平台拒绝"), any(Date.class))).thenReturn(1);

        dispatchService.dispatchDelivery(5L);

        verify(deliveryMapper).markDeliveryFailed(5L, lastClaimToken, "平台拒绝", Date.from(NOW));
        verify(deliveryMapper, never()).markDeliverySuccess(any(), anyString(), anyString(), any(), any());
        verify(reminderMapper, never()).cancelReminder(any(), any(), any());
        verify(reminderMapper, never()).markMissed(any(), any());
    }

    @Test
    void disabledChannelFailsAndAlreadyConfirmedRoundCannotSend()
    {
        NotificationReminder active = activeSendingReminder();
        stubClaim(active);
        channel.setEnabled("1");
        when(deliveryMapper.markDeliveryFailed(eq(5L), anyString(), anyString(), any(Date.class))).thenReturn(1);
        dispatchService.dispatchDelivery(5L);
        verify(deliveryMapper).markDeliveryFailed(5L, lastClaimToken, "通知渠道已停用或不存在，本次未发送", Date.from(NOW));
        verify(sender, never()).send(any(), any(), anyString(), anyString());

        active.setStatus(NotificationReminderStatus.ACTIVE);
        active.setRoundState(NotificationReminderStatus.ROUND_CONFIRMED);
        when(deliveryMapper.markDeliveryCancelled(eq(5L), anyString(), any(Date.class))).thenReturn(1);
        dispatchService.dispatchDelivery(5L);
        verify(deliveryMapper).markDeliveryCancelled(5L, lastClaimToken, Date.from(NOW));
        verify(sender, never()).send(any(), any(), anyString(), anyString());
    }

    @Test
    void oldRoundClaimedDeliveryIsCancelledAfterNewRoundTakesOver()
    {
        NotificationReminder active = activeSendingReminder();
        active.setRoundNo(2);
        stubClaim(active);
        delivery.setRoundNo(1);
        when(deliveryMapper.markDeliveryCancelled(eq(5L), anyString(), any(Date.class))).thenReturn(1);
        dispatchService.dispatchDelivery(5L);
        verify(reminderMapper, never()).updateLastSentAt(any(), any(), any());
        verify(deliveryMapper).markDeliveryCancelled(5L, lastClaimToken, Date.from(NOW));
        verify(sender, never()).send(any(), any(), anyString(), anyString());
    }

    @Test
    void lostClaimNeverLocksReminderOrCallsSender()
    {
        when(cryptoService.isAvailable()).thenReturn(true);
        when(deliveryMapper.claimDelivery(eq(5L), anyString(), any(Date.class))).thenReturn(0);
        dispatchService.dispatchDelivery(5L);
        verify(reminderMapper, never()).selectReminderByIdForUpdate(any());
        verify(deliveryMapper, never()).selectDeliveryById(any());
        verify(sender, never()).send(any(), any(), anyString(), anyString());
    }

    @Test
    void sendTransactionConvertsRuntimeFailureAndOuterDispatchCompensatesUnexpectedErrors() throws Exception
    {
        NotificationReminder active = activeSendingReminder();
        stubClaim(active);
        when(cryptoService.decrypt("secret-cipher")).thenReturn("plain-secret");
        when(cryptoService.decrypt("token-cipher")).thenReturn("token");
        when(urlService.buildDetailUrl(anyString(), anyString())).thenReturn("https://hub.example.com/notification/detail/token");
        when(sender.send(any(), any(), anyString(), anyString())).thenThrow(new IllegalStateException("synthetic-secret-detail"));
        when(deliveryMapper.markDeliveryFailed(eq(5L), anyString(), eq("发送异常，结果未知"), any(Date.class))).thenReturn(1);
        dispatchService.dispatchDelivery(5L);
        verify(deliveryMapper).markDeliveryFailed(5L, lastClaimToken, "发送异常，结果未知", Date.from(NOW));

        NotificationReminderDeliveryMapper failingClaims = mock(NotificationReminderDeliveryMapper.class);
        NotificationCryptoService availableCrypto = mock(NotificationCryptoService.class);
        NotificationReminderSendService brokenSend = mock(NotificationReminderSendService.class);
        when(availableCrypto.isAvailable()).thenReturn(true);
        when(failingClaims.claimDelivery(eq(5L), anyString(), any(Date.class))).thenReturn(1);
        when(brokenSend.sendClaimed(eq(5L), anyString())).thenThrow(new IllegalStateException("synthetic-db-detail"));
        NotificationReminderDispatchService isolated = new NotificationReminderDispatchService(failingClaims,
                availableCrypto, new NotificationKeyService(), brokenSend, properties,
                Clock.fixed(NOW, ZoneOffset.UTC), Runnable::run);
        isolated.dispatchDelivery(5L);
        ArgumentCaptor<String> claim = ArgumentCaptor.forClass(String.class);
        verify(brokenSend).sendClaimed(eq(5L), claim.capture());
        verify(brokenSend).failClaimed(eq(5L), eq(claim.getValue()), eq("发送异常，结果未知"));
        verify(failingClaims, times(1)).claimDelivery(eq(5L), anyString(), any(Date.class));
        for (String name : new String[] { "sendClaimed", "failClaimed", "recoverUnknownSending" })
        {
            boolean found = false;
            for (java.lang.reflect.Method method : NotificationReminderSendService.class.getDeclaredMethods())
            {
                if (method.getName().equals(name))
                {
                    found = true;
                    assertTrue(method.isAnnotationPresent(Transactional.class), name);
                }
            }
            assertTrue(found, name);
        }
    }

    @Test
    void recoveryDelegatesAndCompensationDoesNotOverwriteWrongClaim()
    {
        when(deliveryMapper.recoverSending(anyString(), any(Date.class))).thenReturn(2);
        assertEquals(2, sendService.recoverUnknownSending("服务重启，发送结果未知"));
        when(deliveryMapper.selectDeliveryById(5L)).thenReturn(delivery);
        when(deliveryMapper.selectDeliveryByIdForUpdate(5L)).thenReturn(delivery);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(reminder);
        when(deliveryMapper.markDeliveryFailed(eq(5L), eq("stale-claim"), anyString(), any(Date.class))).thenReturn(0);
        assertFalse(sendService.failClaimed(5L, "stale-claim", "结果未知"));
        assertFalse(sendService.failClaimed(5L, "other-claim", "结果未知"));
    }

    private NotificationReminder activeSendingReminder()
    {
        reminder.setStatus(NotificationReminderStatus.ACTIVE);
        reminder.setRoundNo(1);
        reminder.setRoundState(NotificationReminderStatus.ROUND_WAITING);
        reminder.setRoundScheduledAt(Date.from(Instant.parse("2026-12-22T01:07:00Z")));
        return reminder;
    }

    private void stubClaim(NotificationReminder active)
    {
        when(deliveryMapper.claimDelivery(eq(5L), anyString(), any(Date.class))).thenAnswer(invocation -> {
            lastClaimToken = invocation.getArgument(1);
            return 1;
        });
        when(deliveryMapper.selectDeliveryById(5L)).thenReturn(delivery);
        when(deliveryMapper.selectDeliveryByIdForUpdate(5L)).thenReturn(delivery);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(active);
        when(channelMapper.selectChannelById(7L)).thenReturn(channel);
        when(cryptoService.isAvailable()).thenReturn(true);
        when(senderFactory.supports("WECOM_APP")).thenReturn(true);
        when(senderFactory.get("WECOM_APP")).thenReturn(sender);
    }

    private void stubMaterialize()
    {
        reminderMapperStub();
        when(cryptoService.isAvailable()).thenReturn(true);
        when(cryptoService.encrypt(anyString())).thenReturn("token-cipher");
        when(reminderMapper.advanceOccurrence(eq(9L), any(Date.class), any(Integer.class), any(Integer.class),
                anyString(), any(Date.class), any(Date.class))).thenReturn(1);
    }

    private void reminderMapperStub()
    {
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(reminder);
    }

    private NotificationReminderDelivery capturedDelivery()
    {
        ArgumentCaptor<NotificationReminderDelivery> captor = ArgumentCaptor.forClass(NotificationReminderDelivery.class);
        verify(deliveryMapper).insertDelivery(captor.capture());
        NotificationReminderDelivery created = captor.getValue();
        assertEquals(64, created.getTokenHash().length());
        return created;
    }
}
