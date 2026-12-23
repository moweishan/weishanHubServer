package com.ruoyi.project.notification.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.project.notification.domain.NotificationReminder;
import com.ruoyi.project.notification.domain.NotificationReminderStatus;
import com.ruoyi.project.notification.domain.NotificationScheduleType;
import com.ruoyi.project.notification.domain.NotificationWorkdayException;
import com.ruoyi.project.notification.domain.NotificationWorkdayRequest;
import com.ruoyi.project.notification.mapper.NotificationReminderMapper;
import com.ruoyi.project.notification.mapper.NotificationWorkdayMapper;

/**
 * 工作日历维护与对进行中法定工作日提醒的未来时间重算。
 */
class NotificationWorkdayServiceTest
{
    private static final Instant NOW = Instant.parse("2026-12-22T01:07:30Z");

    private NotificationWorkdayMapper workdayMapper;

    private NotificationReminderMapper reminderMapper;

    private NotificationWorkdayService service;

    @BeforeEach
    void setUp()
    {
        workdayMapper = mock(NotificationWorkdayMapper.class);
        reminderMapper = mock(NotificationReminderMapper.class);
        service = new NotificationWorkdayService(workdayMapper, reminderMapper, new NotificationScheduleService(workdayMapper),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void addValidatesNormalizesAndPersistsAdminOverride()
    {
        NotificationWorkdayRequest req = request("2028-10-02", "HOLIDAY", "  国庆节  ");
        when(workdayMapper.selectWorkdayByDate("2028-10-02")).thenReturn(null);
        when(reminderMapper.selectActiveReminderIdsByScheduleType("WORKDAYS")).thenReturn(Collections.emptyList());
        NotificationWorkdayException saved = service.add(req, "admin");
        assertEquals("2028-10-02", saved.getWorkDate());
        assertEquals("HOLIDAY", saved.getDayType());
        assertEquals("国庆节", saved.getLabel());
        assertEquals("ADMIN", saved.getSource());
        verify(workdayMapper).insertWorkday(any(NotificationWorkdayException.class));
        assertCode(409, () -> {
            when(workdayMapper.selectWorkdayByDate("2028-10-02")).thenReturn(saved);
            service.add(req, "admin");
        });
        assertCode(400, () -> service.add(request("2028-02-30", "HOLIDAY", null), "admin"));
        assertCode(400, () -> service.add(request("2028-02-01", "MAKEUP", null), "admin"));
    }

    @Test
    void updateAndDeleteRequireExistingRowAndTriggerRecalculation()
    {
        NotificationWorkdayException existing = new NotificationWorkdayException();
        existing.setWorkDate("2028-10-02");
        existing.setDayType("HOLIDAY");
        when(workdayMapper.selectWorkdayByDate("2028-10-02")).thenReturn(existing);
        when(workdayMapper.updateWorkday(eq("2028-10-02"), eq("WORKDAY"), eq("调休"), eq("ADMIN"), eq("alice"), any(Date.class)))
                .thenReturn(1);
        when(reminderMapper.selectActiveReminderIdsByScheduleType("WORKDAYS")).thenReturn(null);
        service.update(request("2028-10-02", "WORKDAY", "调休"), "alice");
        verify(workdayMapper).updateWorkday("2028-10-02", "WORKDAY", "调休", "ADMIN", "alice", Date.from(NOW));
        verify(reminderMapper).selectActiveReminderIdsByScheduleType("WORKDAYS");
        when(workdayMapper.deleteWorkday("2028-10-02")).thenReturn(1);
        service.delete("2028-10-02", "alice");
        verify(workdayMapper).deleteWorkday("2028-10-02");
        assertCode(404, () -> service.delete("2028-10-03", "alice"));
    }

    @Test
    void calendarChangeRecalculatesActiveWorkdaysButPreservesStartedWaitingRound()
    {
        // 管理员把今天 2026-12-22 标为法定节假日；北京时间现在 09:07:30
        NotificationWorkdayException holiday = new NotificationWorkdayException();
        holiday.setWorkDate("2026-12-22");
        holiday.setDayType("HOLIDAY");
        when(workdayMapper.selectWorkdayList(null)).thenReturn(Collections.singletonList(holiday));
        NotificationReminder waiting = activeWorkday(9L);
        NotificationReminder confirmed = activeWorkday(10L);
        confirmed.setRoundState(NotificationReminderStatus.ROUND_CONFIRMED);
        when(reminderMapper.selectActiveReminderIdsByScheduleType(NotificationScheduleType.WORKDAYS))
                .thenReturn(Arrays.asList(9L, 10L));
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(waiting);
        when(reminderMapper.selectReminderByIdForUpdate(10L)).thenReturn(confirmed);

        service.rescheduleActiveWorkdayReminders(Date.from(NOW));

        // 已开始轮次继续：下一次轮内节拍 09:10 仍早于下一个未来工作日 12-23 09:00
        verify(reminderMapper).rescheduleNext(9L, Date.from(Instant.parse("2026-12-22T01:10:00Z")),
                NotificationReminderStatus.ROUND_WAITING, waiting.getRoundScheduledAt(), Date.from(NOW));
        // 已确认上一轮/等待下一次日历触发：今天已改为节假日且时刻已过，直接到下一个工作日
        verify(reminderMapper).rescheduleNext(10L, Date.from(Instant.parse("2026-12-23T01:00:00Z")),
                NotificationReminderStatus.ROUND_CONFIRMED, confirmed.getRoundScheduledAt(), Date.from(NOW));
    }

    @Test
    void nonWorkdayOrInactiveRowsAreNotRescheduledAndInvalidYearRejected()
    {
        NotificationReminder ordinary = activeWorkday(9L);
        ordinary.setScheduleType(NotificationScheduleType.DAILY);
        when(reminderMapper.selectActiveReminderIdsByScheduleType("WORKDAYS")).thenReturn(Collections.singletonList(9L));
        when(reminderMapper.selectReminderByIdForUpdate(9L)).thenReturn(ordinary);
        service.rescheduleActiveWorkdayReminders(Date.from(NOW));
        verify(reminderMapper, never()).rescheduleNext(any(), any(), anyString(), any(), any());
        assertCode(400, () -> service.selectWorkdayList(1999));
    }

    private NotificationReminder activeWorkday(Long id)
    {
        NotificationReminder r = new NotificationReminder();
        r.setReminderId(id);
        r.setStatus(NotificationReminderStatus.ACTIVE);
        r.setScheduleType(NotificationScheduleType.WORKDAYS);
        r.setScheduleTime("09:00");
        r.setIntervalMinutes(5);
        r.setRoundNo(1);
        r.setRoundState(NotificationReminderStatus.ROUND_WAITING);
        r.setRoundScheduledAt(Date.from(Instant.parse("2026-12-22T01:00:00Z")));
        r.setNextSendAt(Date.from(Instant.parse("2026-12-22T01:05:00Z")));
        return r;
    }

    private NotificationWorkdayRequest request(String date, String type, String label)
    {
        NotificationWorkdayRequest req = new NotificationWorkdayRequest();
        req.setWorkDate(date);
        req.setDayType(type);
        req.setLabel(label);
        return req;
    }

    private void assertCode(int code, org.junit.jupiter.api.function.Executable executable)
    {
        assertEquals(code, assertThrows(ServiceException.class, executable).getCode());
    }
}
