package com.ruoyi.project.notification.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.project.notification.domain.NotificationScheduleType;
import com.ruoyi.project.notification.domain.NotificationWorkdayException;
import com.ruoyi.project.notification.mapper.NotificationWorkdayMapper;

/**
 * 重复计划与法定工作日历时间算法（固定北京时间）。
 */
class NotificationScheduleServiceTest
{
    private NotificationWorkdayMapper workdayMapper;

    private NotificationScheduleService service;

    @BeforeEach
    void setUp()
    {
        workdayMapper = mock(NotificationWorkdayMapper.class);
        service = new NotificationScheduleService(workdayMapper);
    }

    @Test
    void dailyUsesStrictlyFutureBeijingWallClock()
    {
        Instant now = Instant.parse("2026-12-22T01:00:00Z"); // 北京 09:00 整
        assertEquals(Instant.parse("2026-12-22T02:30:00Z"),
                service.nextAfter("DAILY", "10:30", null, Date.from(now)).toInstant());
        assertEquals(Instant.parse("2026-12-23T01:00:00Z"),
                service.nextAfter("DAILY", "09:00", null, Date.from(now)).toInstant());
        assertEquals(Instant.parse("2026-12-23T01:00:00Z"),
                service.firstOccurrence("DAILY", "09:00", null, Date.from(now)).toInstant());
    }

    @Test
    void fixedWeekdaysSkipWeekendWithoutHolidayCalendar()
    {
        Instant fridayAfterTime = Instant.parse("2026-12-25T02:00:00Z"); // 周五 10:00 北京
        assertEquals(Instant.parse("2026-12-28T01:00:00Z"),
                service.nextAfter("WEEKDAYS", "09:00", null, Date.from(fridayAfterTime)).toInstant());
    }

    @Test
    void customWeeklyUsesMondayOneThroughSundaySixtyFourBitmask()
    {
        int mondayAndThursday = 1 | 8;
        assertEquals(Instant.parse("2026-12-24T02:30:00Z"), service.nextAfter("WEEKLY", "10:30",
                mondayAndThursday, Date.from(Instant.parse("2026-12-22T02:00:00Z"))).toInstant());
        assertEquals(Instant.parse("2026-12-28T02:30:00Z"), service.nextAfter("WEEKLY", "10:30",
                mondayAndThursday, Date.from(Instant.parse("2026-12-24T03:00:00Z"))).toInstant());
        assertEquals(Instant.parse("2026-12-27T01:00:00Z"), service.nextAfter("WEEKLY", "09:00",
                64, Date.from(Instant.parse("2026-12-22T01:00:00Z"))).toInstant());
    }

    @Test
    void statutoryWorkdaysSkipHolidayAndHonorWeekendMakeupDay()
    {
        when(workdayMapper.selectWorkdayList(null)).thenReturn(Arrays.asList(
                exception("2026-12-25", "HOLIDAY"), exception("2026-12-26", "WORKDAY")));
        // 周四 11:00 之后，周五法定节假日应跳过，周六调休上班日照常触发
        assertEquals(Instant.parse("2026-12-26T01:00:00Z"), service.nextAfter("WORKDAYS", "09:00", null,
                Date.from(Instant.parse("2026-12-24T03:00:00Z"))).toInstant());
        // 周六调休日 12:00 之后，周日默认休息，下一次是周一
        assertEquals(Instant.parse("2026-12-28T01:00:00Z"), service.nextAfter("WORKDAYS", "09:00", null,
                Date.from(Instant.parse("2026-12-26T04:00:00Z"))).toInstant());
    }

    @Test
    void workdayWithoutOverrideUsesNormalMondayToFriday()
    {
        when(workdayMapper.selectWorkdayList(null)).thenReturn(Arrays.asList(exception("2026-12-25", "HOLIDAY")));
        assertEquals(Instant.parse("2026-12-24T01:00:00Z"), service.nextAfter("WORKDAYS", "09:00", null,
                Date.from(Instant.parse("2026-12-23T02:00:00Z"))).toInstant());
    }

    @Test
    void roundTickSequenceStrictlyAdvancesAndNeverReturnsPastTick()
    {
        Date base = Date.from(Instant.parse("2026-12-22T01:00:00Z"));
        assertEquals(Instant.parse("2026-12-22T01:10:00Z"),
                service.firstTickAfter(base, 5, Date.from(Instant.parse("2026-12-22T01:07:30Z"))).toInstant());
        assertEquals(Instant.parse("2026-12-22T01:15:00Z"),
                service.firstTickAfter(base, 5, Date.from(Instant.parse("2026-12-22T01:10:00Z"))).toInstant());
        assertEquals(base, service.firstTickAfter(base, 5, Date.from(Instant.parse("2026-12-22T00:59:59Z"))));
    }

    @Test
    void validatesTypeTimeWeeklyMaskAndOnceHasNoNext()
    {
        assertEquals("ONCE", service.normalizeType(null));
        assertEquals("WORKDAYS", service.normalizeType(" workdays "));
        assertCode(400, () -> service.normalizeType("MONTHLY"));
        assertCode(400, () -> service.normalizeScheduleTime("DAILY", "9:00", null));
        assertCode(400, () -> service.normalizeScheduleTime("DAILY", "24:00", null));
        assertCode(400, () -> service.normalizeScheduleTime("WEEKLY", "09:00", 0));
        assertCode(400, () -> service.normalizeScheduleTime("WEEKLY", "09:00", 128));
        assertEquals("09:05", service.normalizeScheduleTime("WEEKLY", "09:05", 127));
        assertCode(400, () -> service.nextAfter("ONCE", "09:00", null, new Date()));
        assertTrue(service.nextAfter("DAILY", "09:00", null, new Date()).after(new Date(0)));
    }

    private void assertCode(int code, org.junit.jupiter.api.function.Executable executable)
    {
        assertEquals(code, assertThrows(ServiceException.class, executable).getCode());
    }

    private NotificationWorkdayException exception(String date, String type)
    {
        NotificationWorkdayException e = new NotificationWorkdayException();
        e.setWorkDate(date);
        e.setDayType(type);
        return e;
    }
}
