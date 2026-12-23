package com.ruoyi.project.notification.domain;

/**
 * 定时提醒的计划类型。
 *
 * @author weishanHub
 */
public final class NotificationScheduleType
{
    public static final String ONCE = "ONCE";

    public static final String DAILY = "DAILY";

    /** 固定周一至周五，不随法定节假日调整 */
    public static final String WEEKDAYS = "WEEKDAYS";

    /** 中国大陆法定工作日：内置节假日/调休例外可后台维护 */
    public static final String WORKDAYS = "WORKDAYS";

    /** 自选每周几；scheduleDays 位掩码：周一=1、周二=2 … 周日=64 */
    public static final String WEEKLY = "WEEKLY";

    public static final int ALL_DAYS_MASK = 127;

    private NotificationScheduleType()
    {
    }

    public static boolean isRecurring(String type)
    {
        return DAILY.equals(type) || WEEKDAYS.equals(type) || WORKDAYS.equals(type) || WEEKLY.equals(type);
    }

    public static boolean isSupported(String type)
    {
        return ONCE.equals(type) || isRecurring(type);
    }
}
