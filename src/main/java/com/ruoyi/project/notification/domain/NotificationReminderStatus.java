package com.ruoyi.project.notification.domain;

/**
 * 定时提醒及单次投递状态常量。
 *
 * @author weishanHub
 */
public final class NotificationReminderStatus
{
    /** 等待首次发送或等待接收人确认 */
    public static final String ACTIVE = "ACTIVE";

    /** 接收人已确认知悉，不再产生新的投递 */
    public static final String CONFIRMED = "CONFIRMED";

    /** 创建者或管理员已取消，不再产生新的投递 */
    public static final String CANCELLED = "CANCELLED";

    /** 一次性提醒在首次计划时间已经错过，不再触发 */
    public static final String MISSED = "MISSED";

    /** 单次投递在发送前因提醒已结束而取消 */
    public static final String DELIVERY_CANCELLED = "CANCELLED";

    /** 尚未开始任何一轮 */
    public static final String ROUND_NONE = "NONE";

    /** 当前一轮等待确认，期间按间隔继续催办 */
    public static final String ROUND_WAITING = "WAITING";

    /** 当前一轮已确认；重复计划等待下一次日历触发 */
    public static final String ROUND_CONFIRMED = "CONFIRMED";

    /** 该次送达尚未确认 */
    public static final String ACK_OPEN = "OPEN";

    /** 该次送达所属轮次已确认 */
    public static final String ACK_CONFIRMED = "CONFIRMED";

    /** 尚未确认就被下一计划时间的新轮次替代 */
    public static final String ACK_SUPERSEDED = "SUPERSEDED";

    /** 手动测试发送，仅用于验证渠道与内容，不参与轮次确认 */
    public static final String ACK_TEST = "TEST";

    public static final String DELIVERY_KIND_REMINDER = "REMINDER";

    public static final String DELIVERY_KIND_TEST = "TEST";

    private NotificationReminderStatus()
    {
    }
}
