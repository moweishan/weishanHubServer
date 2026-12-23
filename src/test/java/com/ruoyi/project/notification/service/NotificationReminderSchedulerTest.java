package com.ruoyi.project.notification.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import com.ruoyi.project.notification.config.NotificationProperties;
import com.ruoyi.project.notification.mapper.NotificationReminderMapper;

/**
 * 单个周期生成异常不能阻断同批其他提醒，也不能跳过已有 PENDING 投递的派发。
 */
class NotificationReminderSchedulerTest
{
    @Test
    void oneBrokenReminderDoesNotBlockOtherDueRemindersOrPendingDispatch()
    {
        NotificationReminderMapper mapper = mock(NotificationReminderMapper.class);
        NotificationReminderOccurrenceService occurrence = mock(NotificationReminderOccurrenceService.class);
        NotificationReminderDispatchService dispatch = mock(NotificationReminderDispatchService.class);
        when(mapper.selectDueReminderIds(any(), anyInt())).thenReturn(Arrays.asList(1L, 2L));
        when(occurrence.materializeDue(1L)).thenThrow(new IllegalStateException("synthetic-lock-timeout"));
        when(occurrence.materializeDue(2L)).thenReturn(true);
        NotificationReminderScheduler scheduler = new NotificationReminderScheduler(mapper, occurrence, dispatch,
                new NotificationProperties(), Clock.fixed(Instant.parse("2026-12-22T01:00:00Z"), ZoneOffset.UTC));

        scheduler.safeScan();

        verify(occurrence).materializeDue(1L);
        verify(occurrence).materializeDue(2L);
        verify(dispatch).scanPending();
    }

    @Test
    void dueQueryFailureStillRunsPendingDispatch()
    {
        NotificationReminderMapper mapper = mock(NotificationReminderMapper.class);
        NotificationReminderOccurrenceService occurrence = mock(NotificationReminderOccurrenceService.class);
        NotificationReminderDispatchService dispatch = mock(NotificationReminderDispatchService.class);
        doThrow(new IllegalStateException("synthetic-db-down")).when(mapper).selectDueReminderIds(any(), anyInt());
        NotificationReminderScheduler scheduler = new NotificationReminderScheduler(mapper, occurrence, dispatch,
                new NotificationProperties(), Clock.fixed(Instant.parse("2026-12-22T01:00:00Z"), ZoneOffset.UTC));

        scheduler.safeScan();

        verify(dispatch).scanPending();
    }
}
