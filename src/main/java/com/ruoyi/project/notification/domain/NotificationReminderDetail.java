package com.ruoyi.project.notification.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * 后台提醒详情：提醒主体与最近若干次投递记录。
 *
 * @author weishanHub
 */
public class NotificationReminderDetail
{
    private NotificationReminder reminder;

    private List<NotificationReminderDelivery> deliveries = new ArrayList<>();

    public NotificationReminder getReminder()
    {
        return reminder;
    }

    public void setReminder(NotificationReminder reminder)
    {
        this.reminder = reminder;
    }

    public List<NotificationReminderDelivery> getDeliveries()
    {
        return deliveries;
    }

    public void setDeliveries(List<NotificationReminderDelivery> deliveries)
    {
        this.deliveries = deliveries == null ? new ArrayList<>() : deliveries;
    }
}
