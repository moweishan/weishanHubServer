package com.ruoyi.project.notification.domain;

/**
 * 草稿测试发送结果，不返回票据或接收人。
 *
 * @author weishanHub
 */
public class NotificationReminderTestResponse
{
    private final boolean success;
    private final String status;
    private final String message;
    private final Long testId;

    public NotificationReminderTestResponse(boolean success, String status, String message, Long testId)
    {
        this.success = success;
        this.status = status;
        this.message = message;
        this.testId = testId;
    }

    public boolean isSuccess() { return success; }
    public String getStatus() { return status; }
    public String getMessage() { return message; }
    public Long getTestId() { return testId; }
}
