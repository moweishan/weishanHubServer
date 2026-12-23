package com.ruoyi.project.notification.domain;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

/**
 * 修改进行中重复提醒的全部可编辑配置。一次性提醒及终态不可编辑，也不能通过本请求改成一次性。
 *
 * @author weishanHub
 */
public class NotificationReminderEditRequest
{
    @NotNull(message = "请选择通知渠道")
    private Long channelId;

    @NotBlank(message = "提醒标题不能为空")
    @Size(max = 200, message = "提醒标题不能超过 200 个字符")
    private String title;

    @NotBlank(message = "提醒内容不能为空")
    @Size(max = 100000, message = "提醒内容不能超过 100000 个字符")
    private String detail;

    @NotBlank(message = "请选择提醒计划")
    private String scheduleType;

    @NotBlank(message = "请选择提醒时间")
    private String scheduleTime;

    private Integer scheduleDays;

    @Min(value = 1, message = "重复间隔不能小于 1 分钟")
    @Max(value = 1440, message = "重复间隔不能超过 1440 分钟")
    private Integer intervalMinutes;

    public Long getChannelId() { return channelId; }
    public void setChannelId(Long channelId) { this.channelId = channelId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
    public String getScheduleType() { return scheduleType; }
    public void setScheduleType(String scheduleType) { this.scheduleType = scheduleType; }
    public String getScheduleTime() { return scheduleTime; }
    public void setScheduleTime(String scheduleTime) { this.scheduleTime = scheduleTime; }
    public Integer getScheduleDays() { return scheduleDays; }
    public void setScheduleDays(Integer scheduleDays) { this.scheduleDays = scheduleDays; }
    public Integer getIntervalMinutes() { return intervalMinutes; }
    public void setIntervalMinutes(Integer intervalMinutes) { this.intervalMinutes = intervalMinutes; }
}
