package com.ruoyi.project.notification.service;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.project.notification.domain.NotificationReminder;
import com.ruoyi.project.notification.domain.NotificationScheduleType;
import com.ruoyi.project.notification.domain.NotificationWorkdayException;
import com.ruoyi.project.notification.mapper.NotificationWorkdayMapper;

/**
 * 提醒计划时间计算，固定使用 Asia/Shanghai（北京时间）。
 *
 * <p>重复计划只保存本地时点 HH:mm 和规则；首次与后续触发时间由服务端时钟计算。
 * WORKDAYS 按例外表覆盖默认周一至周五：HOLIDAY 不上班，WORKDAY 调休上班。
 * 所有 next/first 方法均返回严格晚于给定时刻的候选，因此已过去的计划不会因创建、确认或恢复而补发。</p>
 *
 * @author weishanHub
 */
@Service
public class NotificationScheduleService
{
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static final Pattern TIME_PATTERN = Pattern.compile("^(?:[01]\\d|2[0-3]):[0-5]\\d$");

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final NotificationWorkdayMapper workdayMapper;

    public NotificationScheduleService(NotificationWorkdayMapper workdayMapper)
    {
        this.workdayMapper = workdayMapper;
    }

    public String normalizeType(String raw)
    {
        String type = StringUtils.isBlank(raw) ? NotificationScheduleType.ONCE
                : raw.trim().toUpperCase(Locale.ROOT);
        if (!NotificationScheduleType.isSupported(type))
        {
            throw new ServiceException("提醒计划类型不正确", 400);
        }
        return type;
    }

    /**
     * 校验重复计划参数并返回规范化后的本地 HH:mm。一次性提醒返回 null。
     */
    public String normalizeScheduleTime(String type, String rawTime, Integer scheduleDays)
    {
        if (!NotificationScheduleType.isRecurring(type))
        {
            return null;
        }
        if (StringUtils.isBlank(rawTime) || !TIME_PATTERN.matcher(rawTime.trim()).matches())
        {
            throw new ServiceException("重复计划需要设置合法的提醒时间 HH:mm", 400);
        }
        if (NotificationScheduleType.WEEKLY.equals(type))
        {
            if (scheduleDays == null || scheduleDays < 1 || scheduleDays > NotificationScheduleType.ALL_DAYS_MASK)
            {
                throw new ServiceException("自定义每周提醒至少选择一个星期，且只能使用周一至周日的组合", 400);
            }
        }
        return normalizeTime(parseTime(rawTime.trim()));
    }

    public Date firstOccurrence(String type, String scheduleTime, Integer scheduleDays, Date after)
    {
        return nextAfter(type, scheduleTime, scheduleDays, after);
    }

    /**
     * 严格晚于 after 的下一次计划；仅用于重复计划。
     */
    public Date nextAfter(String type, String scheduleTime, Integer scheduleDays, Date after)
    {
        if (!NotificationScheduleType.isRecurring(type))
        {
            throw new ServiceException("一次性提醒没有后续日历计划", 400);
        }
        if (after == null)
        {
            throw new ServiceException("计划基准时间不能为空", 500);
        }
        LocalTime time = parseTime(scheduleTime);
        Map<LocalDate, String> exceptions = NotificationScheduleType.WORKDAYS.equals(type)
                ? loadWorkdayExceptions() : null;
        LocalDate date = after.toInstant().atZone(ZONE).toLocalDate();
        for (int guard = 0; guard < 4000; guard++)
        {
            ZonedDateTime candidate = ZonedDateTime.of(date, time, ZONE);
            if (candidate.toInstant().isAfter(after.toInstant()) && allowed(date, type, scheduleDays, exceptions))
            {
                return Date.from(candidate.toInstant());
            }
            date = date.plusDays(1);
        }
        throw new ServiceException("未来没有可用的提醒日期，请检查工作日历", 500);
    }

    public Date nextAfter(NotificationReminder reminder, Date after)
    {
        return nextAfter(reminder.getScheduleType(), reminder.getScheduleTime(), reminder.getScheduleDays(), after);
    }

    /**
     * 从轮次名义时间开始、间隔为 intervalMinutes 的序列中，取严格晚于 after 的第一个时刻。
     */
    public Date firstTickAfter(Date roundScheduledAt, Integer intervalMinutes, Date after)
    {
        if (roundScheduledAt == null || intervalMinutes == null || intervalMinutes < 1 || after == null)
        {
            throw new ServiceException("轮次重复时间参数不正确", 500);
        }
        long step = intervalMinutes.longValue() * 60000L;
        long base = roundScheduledAt.getTime();
        if (base > after.getTime())
        {
            return new Date(base);
        }
        long index = (after.getTime() - base) / step + 1L;
        return new Date(base + index * step);
    }

    private boolean allowed(LocalDate date, String type, Integer scheduleDays, Map<LocalDate, String> exceptions)
    {
        if (NotificationScheduleType.DAILY.equals(type))
        {
            return true;
        }
        if (NotificationScheduleType.WEEKDAYS.equals(type))
        {
            return date.getDayOfWeek().getValue() <= DayOfWeek.FRIDAY.getValue();
        }
        if (NotificationScheduleType.WEEKLY.equals(type))
        {
            int bit = 1 << (date.getDayOfWeek().getValue() - 1);
            return scheduleDays != null && (scheduleDays & bit) != 0;
        }
        if (NotificationScheduleType.WORKDAYS.equals(type))
        {
            String override = exceptions.get(date);
            if ("WORKDAY".equals(override))
            {
                return true;
            }
            if ("HOLIDAY".equals(override))
            {
                return false;
            }
            return date.getDayOfWeek().getValue() <= DayOfWeek.FRIDAY.getValue();
        }
        return false;
    }

    private Map<LocalDate, String> loadWorkdayExceptions()
    {
        Map<LocalDate, String> result = new HashMap<>();
        List<NotificationWorkdayException> rows = workdayMapper.selectWorkdayList(null);
        if (rows != null)
        {
            for (NotificationWorkdayException row : rows)
            {
                if (row == null || StringUtils.isBlank(row.getWorkDate()))
                {
                    continue;
                }
                try
                {
                    result.put(LocalDate.parse(row.getWorkDate()), row.getDayType());
                }
                catch (DateTimeParseException ignored)
                {
                    // 异常日期不参与计算；新增/修改接口已经拒绝非法格式
                }
            }
        }
        return result;
    }

    private LocalTime parseTime(String value)
    {
        if (value == null || !TIME_PATTERN.matcher(value).matches())
        {
            throw new ServiceException("提醒时间格式必须为 HH:mm", 500);
        }
        try
        {
            return LocalTime.parse(value, TIME_FORMAT);
        }
        catch (DateTimeParseException e)
        {
            throw new ServiceException("提醒时间格式必须为 HH:mm", 500);
        }
    }

    private String normalizeTime(LocalTime time)
    {
        return time.format(TIME_FORMAT);
    }
}
