package com.ruoyi.project.notification.domain;

import java.util.Date;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * 后台创建定时提醒的请求。
 *
 * @author weishanHub
 */
public class NotificationReminderCreateRequest
{
    @NotNull(message = "请选择通知渠道")
    private Long channelId;

    @NotBlank(message = "提醒标题不能为空")
    @Size(max = 200, message = "提醒标题不能超过 200 个字符")
    private String title;

    @NotBlank(message = "提醒内容不能为空")
    @Size(max = 100000, message = "提醒内容不能超过 100000 个字符")
    private String detail;

    /** 省略时兼容旧客户端，按 ONCE 处理 */
    private String scheduleType;

    /** 重复计划的本地点时 HH:mm */
    private String scheduleTime;

    /** WEEKLY 自选星期位掩码，1-127 */
    private Integer scheduleDays;

    @Min(value = 1, message = "重复间隔不能小于 1 分钟")
    @Max(value = 1440, message = "重复间隔不能超过 1440 分钟")
    private Integer intervalMinutes;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date firstSendAt;

    public Long getChannelId()
    {
        return channelId;
    }

    public void setChannelId(Long channelId)
    {
        this.channelId = channelId;
    }

    public String getTitle()
    {
        return title;
    }

    public void setTitle(String title)
    {
        this.title = title;
    }

    public String getDetail()
    {
        return detail;
    }

    public void setDetail(String detail)
    {
        this.detail = detail;
    }

    public Integer getIntervalMinutes()
    {
        return intervalMinutes;
    }

    public String getScheduleType()
    {
        return scheduleType;
    }

    public void setScheduleType(String scheduleType)
    {
        this.scheduleType = scheduleType;
    }

    public String getScheduleTime()
    {
        return scheduleTime;
    }

    public void setScheduleTime(String scheduleTime)
    {
        this.scheduleTime = scheduleTime;
    }

    public Integer getScheduleDays()
    {
        return scheduleDays;
    }

    public void setScheduleDays(Integer scheduleDays)
    {
        this.scheduleDays = scheduleDays;
    }

    public void setIntervalMinutes(Integer intervalMinutes)
    {
        this.intervalMinutes = intervalMinutes;
    }

    public Date getFirstSendAt()
    {
        return firstSendAt;
    }

    public void setFirstSendAt(Date firstSendAt)
    {
        this.firstSendAt = firstSendAt;
    }
}
