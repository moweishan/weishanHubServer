package com.ruoyi.project.notification.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.project.notification.domain.NotificationReminder;
import com.ruoyi.project.notification.domain.NotificationReminderStatus;
import com.ruoyi.project.notification.domain.NotificationScheduleType;
import com.ruoyi.project.notification.domain.NotificationWorkdayException;
import com.ruoyi.project.notification.domain.NotificationWorkdayRequest;
import com.ruoyi.project.notification.mapper.NotificationReminderMapper;
import com.ruoyi.project.notification.mapper.NotificationWorkdayMapper;

/**
 * 法定工作日历例外维护。保存/删除后立即重算进行中的 WORKDAYS 提醒下一次未来触发；
 * 已送达通知和当前已开始的确认轮次不撤回。
 *
 * @author weishanHub
 */
@Service
public class NotificationWorkdayService
{
    private final NotificationWorkdayMapper workdayMapper;

    private final NotificationReminderMapper reminderMapper;

    private final NotificationScheduleService scheduleService;

    private final Clock clock;

    public NotificationWorkdayService(NotificationWorkdayMapper workdayMapper,
            NotificationReminderMapper reminderMapper, NotificationScheduleService scheduleService,
            @Qualifier("notificationClock") Clock clock)
    {
        this.workdayMapper = workdayMapper;
        this.reminderMapper = reminderMapper;
        this.scheduleService = scheduleService;
        this.clock = clock;
    }

    public List<NotificationWorkdayException> selectWorkdayList(Integer year)
    {
        if (year != null && (year < 2000 || year > 2100))
        {
            throw new ServiceException("年份必须在 2000–2100 之间", 400);
        }
        return workdayMapper.selectWorkdayList(year);
    }

    @Transactional(rollbackFor = Exception.class)
    public NotificationWorkdayException add(NotificationWorkdayRequest request, String username)
    {
        String date = validDate(request == null ? null : request.getWorkDate());
        String type = validType(request == null ? null : request.getDayType());
        String label = StringUtils.trimToNull(request.getLabel());
        assertLabel(label);
        if (workdayMapper.selectWorkdayByDate(date) != null)
        {
            throw new ServiceException("该日期已有工作日历设置：" + date, 409);
        }
        Date now = Date.from(clock.instant());
        NotificationWorkdayException row = new NotificationWorkdayException();
        row.setWorkDate(date);
        row.setDayType(type);
        row.setLabel(label);
        row.setSource("ADMIN");
        row.setCreateBy(username);
        row.setCreateTime(now);
        row.setUpdateBy(username);
        row.setUpdateTime(now);
        workdayMapper.insertWorkday(row);
        rescheduleActiveWorkdayReminders(now);
        return row;
    }

    @Transactional(rollbackFor = Exception.class)
    public NotificationWorkdayException update(NotificationWorkdayRequest request, String username)
    {
        String date = validDate(request == null ? null : request.getWorkDate());
        String type = validType(request.getDayType());
        String label = StringUtils.trimToNull(request.getLabel());
        assertLabel(label);
        if (workdayMapper.selectWorkdayByDate(date) == null)
        {
            throw new ServiceException("工作日历设置不存在：" + date, 404);
        }
        Date now = Date.from(clock.instant());
        if (workdayMapper.updateWorkday(date, type, label, "ADMIN", username, now) != 1)
        {
            throw new ServiceException("工作日历修改失败，请刷新后重试", 409);
        }
        rescheduleActiveWorkdayReminders(now);
        return workdayMapper.selectWorkdayByDate(date);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(String workDate, String username)
    {
        String date = validDate(workDate);
        if (workdayMapper.selectWorkdayByDate(date) == null)
        {
            throw new ServiceException("工作日历设置不存在：" + date, 404);
        }
        Date now = Date.from(clock.instant());
        if (workdayMapper.deleteWorkday(date) != 1)
        {
            throw new ServiceException("工作日历删除失败，请刷新后重试", 409);
        }
        rescheduleActiveWorkdayReminders(now);
    }

    /**
     * 只调整调度时间，不新增投递、不撤销历史、不清除当前 WAITING 轮次。
     */
    public void rescheduleActiveWorkdayReminders(Date now)
    {
        List<Long> ids = reminderMapper.selectActiveReminderIdsByScheduleType(NotificationScheduleType.WORKDAYS);
        if (ids == null || ids.isEmpty())
        {
            return;
        }
        for (Long id : ids)
        {
            NotificationReminder reminder = reminderMapper.selectReminderByIdForUpdate(id);
            if (reminder == null || !NotificationReminderStatus.ACTIVE.equals(reminder.getStatus())
                    || !NotificationScheduleType.WORKDAYS.equals(reminder.getScheduleType()))
            {
                continue;
            }
            String state = reminder.getRoundState() == null ? NotificationReminderStatus.ROUND_NONE
                    : reminder.getRoundState();
            Date next;
            if (NotificationReminderStatus.ROUND_WAITING.equals(state) && reminder.getRoundScheduledAt() != null)
            {
                Date boundary = scheduleService.nextAfter(reminder, now);
                Date nextTick = scheduleService.firstTickAfter(reminder.getRoundScheduledAt(),
                        reminder.getIntervalMinutes(), now);
                next = nextTick.before(boundary) ? nextTick : boundary;
            }
            else
            {
                next = scheduleService.nextAfter(reminder, now);
            }
            reminderMapper.rescheduleNext(id, next, state, reminder.getRoundScheduledAt(), now);
        }
    }

    private String validDate(String raw)
    {
        String date = StringUtils.trimToEmpty(raw);
        if (!date.matches("\\d{4}-\\d{2}-\\d{2}"))
        {
            throw new ServiceException("日期格式必须为 yyyy-MM-dd", 400);
        }
        try
        {
            LocalDate.parse(date);
        }
        catch (DateTimeParseException e)
        {
            throw new ServiceException("日期不是合法的公历日期", 400);
        }
        return date;
    }

    private String validType(String raw)
    {
        if (!"HOLIDAY".equals(raw) && !"WORKDAY".equals(raw))
        {
            throw new ServiceException("日期类型只能是 HOLIDAY 或 WORKDAY", 400);
        }
        return raw;
    }

    private void assertLabel(String label)
    {
        if (label != null && label.length() > 100)
        {
            throw new ServiceException("名称不能超过 100 个字符", 400);
        }
    }
}
