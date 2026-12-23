package com.ruoyi.project.notification.domain;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

/**
 * 表单内草稿测试发送请求：只带当前未保存的标题、正文和所选渠道。
 *
 * @author weishanHub
 */
public class NotificationReminderDraftTestRequest
{
    @NotNull(message = "请选择通知渠道")
    private Long channelId;

    @NotBlank(message = "提醒标题不能为空")
    @Size(max = 200, message = "提醒标题不能超过 200 个字符")
    private String title;

    @NotBlank(message = "提醒内容不能为空")
    @Size(max = 100000, message = "提醒内容不能超过 100000 个字符")
    private String detail;

    public Long getChannelId() { return channelId; }
    public void setChannelId(Long channelId) { this.channelId = channelId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
}
