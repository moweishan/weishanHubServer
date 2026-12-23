package com.ruoyi.project.notification.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.project.notification.domain.NotificationAccessContext;
import com.ruoyi.project.notification.domain.NotificationChannel;
import com.ruoyi.project.notification.domain.NotificationDetailResult;
import com.ruoyi.project.notification.domain.NotificationRecord;
import com.ruoyi.project.notification.domain.NotificationReminder;
import com.ruoyi.project.notification.domain.NotificationReminderDelivery;
import com.ruoyi.project.notification.domain.NotificationReminderDraftTestRequest;
import com.ruoyi.project.notification.domain.NotificationReminderEditRequest;
import com.ruoyi.project.notification.domain.NotificationReminderStatus;
import com.ruoyi.project.notification.domain.NotificationReminderTestMessage;
import com.ruoyi.project.notification.domain.NotificationReminderTestResponse;
import com.ruoyi.project.notification.domain.NotificationScheduleType;
import com.ruoyi.project.notification.domain.NotificationSendResult;
import com.ruoyi.project.notification.mapper.NotificationChannelMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderDeliveryMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderTestMapper;
import com.ruoyi.project.notification.mapper.NotificationWorkdayMapper;

/**
 * 重复提醒全配置编辑即时生效、快照刷新，以及未保存草稿测试发送/只读预览。
 */
class NotificationReminderEditAndDraftTestServiceTest
{
    /** 北京时间 2026-12-23 09:30:00 */
    private static final Instant NOW = Instant.parse("2026-12-23T01:30:00Z");
    private static final String WX = "Mozilla/5.0 MicroMessenger/8.0";

    private NotificationReminderMapper reminderMapper;
    private NotificationReminderDeliveryMapper deliveryMapper;
    private NotificationChannelMapper channelMapper;
    private NotificationSenderFactory senderFactory;
    private NotificationSender sender;
    private NotificationCryptoService cryptoService;
    private NotificationUrlService urlService;
    private NotificationReminderService service;
    private NotificationWorkdayMapper workdayMapper;

    @BeforeEach
    void setUp()
    {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        reminderMapper = mock(NotificationReminderMapper.class);
        deliveryMapper = mock(NotificationReminderDeliveryMapper.class);
        channelMapper = mock(NotificationChannelMapper.class);
        senderFactory = mock(NotificationSenderFactory.class);
        sender = mock(NotificationSender.class);
        cryptoService = mock(NotificationCryptoService.class);
        urlService = mock(NotificationUrlService.class);
        workdayMapper = mock(NotificationWorkdayMapper.class);
        NotificationScheduleService schedule = new NotificationScheduleService(workdayMapper);
        service = new NotificationReminderService(reminderMapper, deliveryMapper, channelMapper, senderFactory,
                cryptoService, urlService, new NotificationKeyService(), schedule, clock);
    }

    @Test
    void editAllFieldsImmediatelyUpdatesCurrentWaitingRoundAndFutureSchedule()
    {
        NotificationReminder r = reminder(NotificationReminderStatus.ROUND_WAITING);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(r);
        when(channelMapper.selectChannelById(8L)).thenReturn(channel(8L, "0"));
        when(senderFactory.supports("WECOM_APP")).thenReturn(true);
        when(reminderMapper.updateEditableConfig(r)).thenReturn(1);
        NotificationReminderEditRequest req = editRequest(8L, "  新标题  ", "## 新正文", "DAILY", "09:35", null, 10);

        NotificationReminder saved = service.updateContent(9L, req, 42L, "alice", false);

        assertEquals("新标题", saved.getTitle());
        assertEquals("## 新正文", saved.getDetail());
        assertEquals(8L, saved.getChannelId());
        assertEquals("新渠道", saved.getChannelName());
        assertEquals("wxother", saved.getChannelRouteCode());
        assertEquals(10, saved.getIntervalMinutes());
        assertEquals("09:35", saved.getScheduleTime());
        // 保存时刻09:30 + 新间隔10分钟 = 09:40；新计划下一边界今天09:35更早，因此下一次是边界09:35（北京时间=01:35Z）
        assertEquals(Instant.parse("2026-12-23T01:35:00Z"), saved.getNextSendAt().toInstant());
        assertEquals(2, saved.getRoundNo());
        assertEquals(NotificationReminderStatus.ROUND_WAITING, saved.getRoundState());
        verify(reminderMapper).updateEditableConfig(r);
        verify(deliveryMapper).refreshOpenAttemptSnapshots(9L, 2, "新标题", "## 新正文", Date.from(NOW));
        verify(cryptoService).requireAvailable();
    }

    @Test
    void editCanSwitchRecurringTypeAndUsesNewIntervalWhenBeforeNextBoundary()
    {
        NotificationReminder r = reminder(NotificationReminderStatus.ROUND_WAITING);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(r);
        when(channelMapper.selectChannelById(8L)).thenReturn(channel(8L, "0"));
        when(senderFactory.supports("WECOM_APP")).thenReturn(true);
        when(reminderMapper.updateEditableConfig(r)).thenReturn(1);
        NotificationReminderEditRequest req = editRequest(8L, "每周提醒", "正文", "weekly", "10:00", 1 | 8, 1);

        NotificationReminder saved = service.updateContent(9L, req, 1L, "admin", true);

        assertEquals(NotificationScheduleType.WEEKLY, saved.getScheduleType());
        assertEquals(Integer.valueOf(9), saved.getScheduleDays());
        // 周三09:30改为周一/周四10:00，下一边界是周四10:00；先按新间隔1分钟在09:31继续当前轮
        assertEquals(Instant.parse("2026-12-23T01:31:00Z"), saved.getNextSendAt().toInstant());
    }

    @Test
    void editRecomputesDirectlyWhenNoRoundWaitingAndNeverRetroactivelyTouchesSnapshots()
    {
        NotificationReminder r = reminder(NotificationReminderStatus.ROUND_CONFIRMED);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(r);
        when(channelMapper.selectChannelById(8L)).thenReturn(channel(8L, "0"));
        when(senderFactory.supports("WECOM_APP")).thenReturn(true);
        when(reminderMapper.updateEditableConfig(r)).thenReturn(1);
        NotificationReminderEditRequest req = editRequest(8L, "新标题", "新正文", "WEEKDAYS", "10:30", null, 15);

        NotificationReminder saved = service.updateContent(9L, req, 42L, "alice", false);

        assertEquals(Instant.parse("2026-12-23T02:30:00Z"), saved.getNextSendAt().toInstant());
        verify(deliveryMapper, never()).refreshOpenAttemptSnapshots(any(), any(), anyString(), anyString(), any());
        verify(reminderMapper, never()).updateReminderContent(any(), any(), any(), any(), any());
    }

    @Test
    void editRejectsOnceTerminalOwnershipAndInvalidTargetConfig()
    {
        NotificationReminder once = reminder(NotificationReminderStatus.ROUND_NONE);
        once.setScheduleType(NotificationScheduleType.ONCE);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(once);
        assertEquals(409, assertThrows(ServiceException.class, () -> service.updateContent(9L,
                editRequest(8L, "t", "d", "DAILY", "09:00", null, 5), 1L, "admin", true)).getCode());

        NotificationReminder cancelled = reminder(NotificationReminderStatus.ROUND_WAITING);
        cancelled.setStatus(NotificationReminderStatus.CANCELLED);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(cancelled);
        assertEquals(409, assertThrows(ServiceException.class, () -> service.updateContent(9L,
                editRequest(8L, "t", "d", "DAILY", "09:00", null, 5), 1L, "admin", true)).getCode());

        NotificationReminder active = reminder(NotificationReminderStatus.ROUND_WAITING);
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(active);
        assertEquals(403, assertThrows(ServiceException.class, () -> service.updateContent(9L,
                editRequest(8L, "t", "d", "DAILY", "09:00", null, 5), 99L, "other", false)).getCode());
        assertEquals(400, assertThrows(ServiceException.class, () -> service.updateContent(9L,
                editRequest(8L, "t", "d", "ONCE", "09:00", null, 5), 1L, "admin", true)).getCode());
        assertEquals(400, assertThrows(ServiceException.class, () -> service.updateContent(9L,
                editRequest(8L, "t", "d", "WEEKLY", "09:00", null, 5), 1L, "admin", true)).getCode());
        NotificationReminderEditRequest badInterval = editRequest(8L, "t", "d", "DAILY", "09:00", null, 0);
        assertEquals(400, assertThrows(ServiceException.class, () -> service.updateContent(9L, badInterval, 1L, "admin", true)).getCode());
    }

    @Test
    void draftTestSendPersistsIndependentSnapshotUsesRealChannelAndDoesNotNeedReminder()
    {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        NotificationReminderTestMapper testMapper = mock(NotificationReminderTestMapper.class);
        when(channelMapper.selectChannelById(8L)).thenReturn(channel(8L, "0"));
        when(senderFactory.supports("WECOM_APP")).thenReturn(true);
        when(senderFactory.get("WECOM_APP")).thenReturn(sender);
        when(cryptoService.encrypt(anyString())).thenReturn("draft-token-cipher");
        when(cryptoService.decrypt("secret-cipher")).thenReturn("plain-secret");
        when(urlService.resolveBaseUrl()).thenReturn("https://hub.example.com");
        when(urlService.buildDetailUrl(eq("https://hub.example.com"), anyString()))
                .thenReturn("https://hub.example.com/notification/detail/draft-token");
        when(testMapper.insertTestMessage(any(NotificationReminderTestMessage.class))).thenAnswer(invocation -> {
            ((NotificationReminderTestMessage) invocation.getArgument(0)).setTestId(77L);
            return 1;
        });
        when(sender.send(any(), any(), anyString(), anyString())).thenReturn(NotificationSendResult.success("test-msg"));
        when(testMapper.markSuccess(eq(77L), eq("test-msg"), any(Date.class), any(Date.class))).thenReturn(1);
        NotificationReminderTestSendService testService = new NotificationReminderTestSendService(testMapper,
                channelMapper, cryptoService, new NotificationKeyService(), senderFactory, urlService, clock);
        NotificationReminderDraftTestRequest req = draft("  尚未保存的标题  ", "## 尚未保存的正文");

        NotificationReminderTestResponse response = testService.sendDraft(req, 42L, "alice");

        assertTrue(response.isSuccess());
        assertEquals("SUCCESS", response.getStatus());
        assertEquals(77L, response.getTestId());
        ArgumentCaptor<NotificationReminderTestMessage> stored = ArgumentCaptor.forClass(NotificationReminderTestMessage.class);
        verify(testMapper).insertTestMessage(stored.capture());
        assertEquals("尚未保存的标题", stored.getValue().getTitle());
        assertEquals("## 尚未保存的正文", stored.getValue().getDetail());
        assertEquals(42L, stored.getValue().getOwnerId());
        assertEquals("alice", stored.getValue().getCreateBy());
        assertNull(stored.getValue().getStatus());
        ArgumentCaptor<NotificationRecord> record = ArgumentCaptor.forClass(NotificationRecord.class);
        verify(sender).send(record.capture(), any(), eq("plain-secret"),
                eq("https://hub.example.com/notification/detail/draft-token"));
        assertEquals("【测试】尚未保存的标题", record.getValue().getTitle());
        assertTrue(record.getValue().getDetail().contains("## 尚未保存的正文"));
        verify(testMapper).markSuccess(77L, "test-msg", Date.from(NOW), Date.from(NOW.plusSeconds(3600)));
        verify(reminderMapper, never()).insertReminder(any());
        verify(deliveryMapper, never()).insertDelivery(any());
    }

    @Test
    void draftTestSendFailureIsReportedAndStillCreatesNoReminderOrDelivery()
    {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        NotificationReminderTestMapper testMapper = mock(NotificationReminderTestMapper.class);
        when(channelMapper.selectChannelById(8L)).thenReturn(channel(8L, "0"));
        when(senderFactory.supports("WECOM_APP")).thenReturn(true);
        when(senderFactory.get("WECOM_APP")).thenReturn(sender);
        when(cryptoService.encrypt(anyString())).thenReturn("draft-token-cipher");
        when(cryptoService.decrypt("secret-cipher")).thenReturn("plain-secret");
        when(urlService.resolveBaseUrl()).thenReturn("https://hub.example.com");
        when(urlService.buildDetailUrl(eq("https://hub.example.com"), anyString()))
                .thenReturn("https://hub.example.com/notification/detail/draft-token");
        when(testMapper.insertTestMessage(any(NotificationReminderTestMessage.class))).thenAnswer(invocation -> {
            ((NotificationReminderTestMessage) invocation.getArgument(0)).setTestId(78L);
            return 1;
        });
        when(sender.send(any(), any(), anyString(), anyString())).thenReturn(NotificationSendResult.failure("平台拒绝"));
        NotificationReminderTestSendService testService = new NotificationReminderTestSendService(testMapper,
                channelMapper, cryptoService, new NotificationKeyService(), senderFactory, urlService, clock);

        NotificationReminderTestResponse response = testService.sendDraft(draft("标题", "正文"), 42L, "alice");

        assertFalse(response.isSuccess());
        assertEquals("FAILED", response.getStatus());
        assertEquals("平台拒绝", response.getMessage());
        verify(testMapper).markFailure(78L, "平台拒绝", Date.from(NOW));
        verify(testMapper, never()).markSuccess(any(), anyString(), any(), any());
        verify(reminderMapper, never()).insertReminder(any());
        verify(deliveryMapper, never()).insertDelivery(any());
    }

    @Test
    void draftPreviewIsReadonlyWechatWindowOrLoginPermissionAndNoReminderInfo()
    {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        NotificationReminderTestMapper testMapper = mock(NotificationReminderTestMapper.class);
        NotificationReminderTestSendService testService = new NotificationReminderTestSendService(testMapper,
                channelMapper, cryptoService, new NotificationKeyService(), senderFactory, urlService, clock);
        NotificationReminderTestMessage msg = previewMessage(WITHIN);
        String token = String.join("", Collections.nCopies(43, "P"));
        when(testMapper.selectByTokenHash(anyString())).thenReturn(msg);

        NotificationDetailResult wx = testService.loadPreview(token, new NotificationAccessContext(false, false, WX));
        assertTrue(wx.isSuccess());
        assertTrue(wx.getData().isPreview());
        assertNull(wx.getData().getReminder());
        assertEquals("尚未保存的标题", wx.getData().getTitle());
        assertEquals("## 尚未保存的正文", wx.getData().getDetail());
        assertEquals("WECHAT", wx.getData().getAccessMode());
        assertFalse(wx.getData().isExpired());
        assertEquals(401, testService.loadPreview(token, new NotificationAccessContext(false, false, "Mozilla/5.0")).getCode());
        NotificationDetailResult login = testService.loadPreview(token,
                new NotificationAccessContext(true, true, "Mozilla/5.0", "alice"));
        assertTrue(login.isSuccess());
        assertEquals("LOGIN", login.getData().getAccessMode());

        msg.setExpiresAt(Date.from(NOW));
        assertEquals(401, testService.loadPreview(token, new NotificationAccessContext(false, false, WX)).getCode());
        assertTrue(testService.loadPreview(token, new NotificationAccessContext(true, true, "Mozilla/5.0", "alice")).getData().isExpired());
        msg.setStatus("FAILED");
        assertEquals(404, testService.loadPreview(token, new NotificationAccessContext(true, true, "Mozilla/5.0", "alice")).getCode());
    }

    private static final Date WITHIN = Date.from(NOW.plusSeconds(600));

    private NotificationReminderTestMessage previewMessage(Date expiresAt)
    {
        NotificationReminderTestMessage m = new NotificationReminderTestMessage();
        m.setTestId(77L);
        m.setStatus("SUCCESS");
        m.setTitle("尚未保存的标题");
        m.setDetail("## 尚未保存的正文");
        m.setSentAt(Date.from(NOW));
        m.setExpiresAt(expiresAt);
        return m;
    }

    private NotificationReminderDraftTestRequest draft(String title, String detail)
    {
        NotificationReminderDraftTestRequest r = new NotificationReminderDraftTestRequest();
        r.setChannelId(8L);
        r.setTitle(title);
        r.setDetail(detail);
        return r;
    }

    private NotificationReminderEditRequest editRequest(Long channelId, String title, String detail, String type,
            String time, Integer days, Integer interval)
    {
        NotificationReminderEditRequest r = new NotificationReminderEditRequest();
        r.setChannelId(channelId);
        r.setTitle(title);
        r.setDetail(detail);
        r.setScheduleType(type);
        r.setScheduleTime(time);
        r.setScheduleDays(days);
        r.setIntervalMinutes(interval);
        return r;
    }

    private NotificationReminder reminder(String roundState)
    {
        NotificationReminder r = new NotificationReminder();
        r.setReminderId(9L);
        r.setOwnerId(42L);
        r.setChannelId(7L);
        r.setChannelName("旧渠道");
        r.setChannelRouteCode("wxapp");
        r.setTitle("旧标题");
        r.setDetail("旧正文");
        r.setScheduleType(NotificationScheduleType.DAILY);
        r.setScheduleTime("09:00");
        r.setIntervalMinutes(5);
        r.setDetailBaseUrl("https://old.example.com");
        r.setFirstSendAt(Date.from(Instant.parse("2026-12-22T01:00:00Z")));
        r.setNextSendAt(Date.from(Instant.parse("2026-12-23T01:35:00Z")));
        r.setStatus(NotificationReminderStatus.ACTIVE);
        r.setRoundNo(2);
        r.setRoundState(roundState);
        r.setRoundScheduledAt(Date.from(Instant.parse("2026-12-23T01:00:00Z")));
        r.setDeliverySeq(4);
        return r;
    }

    private NotificationChannel channel(Long id, String enabled)
    {
        NotificationChannel c = new NotificationChannel();
        c.setChannelId(id);
        c.setChannelName(id == 8L ? "新渠道" : "旧渠道");
        c.setRouteCode(id == 8L ? "wxother" : "wxapp");
        c.setProvider("WECOM_APP");
        c.setEnabled(enabled);
        c.setCorpId("corp");
        c.setAgentId(1001);
        c.setToUser("zhangsan");
        c.setSecretCipher("secret-cipher");
        return c;
    }
}
