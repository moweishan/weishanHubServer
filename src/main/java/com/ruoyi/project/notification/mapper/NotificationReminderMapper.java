package com.ruoyi.project.notification.mapper;

import java.util.Date;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ruoyi.project.notification.domain.NotificationReminder;

/**
 * 定时提醒主体 Mapper。
 *
 * @author weishanHub
 */
public interface NotificationReminderMapper
{
    int insertReminder(NotificationReminder reminder);

    NotificationReminder selectReminderById(Long reminderId);

    NotificationReminder selectReminderByIdForUpdate(Long reminderId);

    List<NotificationReminder> selectReminderList(@Param("query") NotificationReminder query,
            @Param("ownerId") Long ownerId);

    List<Long> selectDueReminderIds(@Param("now") Date now, @Param("limit") int limit);

    int advanceOccurrence(@Param("reminderId") Long reminderId, @Param("nextSendAt") Date nextSendAt,
            @Param("deliverySeq") Integer deliverySeq, @Param("roundNo") Integer roundNo,
            @Param("roundState") String roundState, @Param("roundScheduledAt") Date roundScheduledAt,
            @Param("updateTime") Date updateTime);

    int rescheduleNext(@Param("reminderId") Long reminderId, @Param("nextSendAt") Date nextSendAt,
            @Param("roundState") String roundState, @Param("roundScheduledAt") Date roundScheduledAt,
            @Param("updateTime") Date updateTime);

    int confirmRound(@Param("reminderId") Long reminderId, @Param("status") String status,
            @Param("confirmedAt") Date confirmedAt, @Param("confirmedVia") String confirmedVia,
            @Param("confirmedBy") String confirmedBy, @Param("nextSendAt") Date nextSendAt,
            @Param("updateTime") Date updateTime);

    int markMissed(@Param("reminderId") Long reminderId, @Param("updateTime") Date updateTime);

    int updateReminderContent(@Param("reminderId") Long reminderId, @Param("title") String title,
            @Param("detail") String detail, @Param("updateBy") String updateBy, @Param("updateTime") Date updateTime);

    /**
     * 更新全部可编辑配置；仅命中 ACTIVE 且非 ONCE 的提醒。
     */
    int updateEditableConfig(NotificationReminder reminder);

    List<Long> selectActiveReminderIdsByScheduleType(@Param("scheduleType") String scheduleType);

    int cancelReminder(@Param("reminderId") Long reminderId, @Param("cancelledAt") Date cancelledAt,
            @Param("cancelledBy") String cancelledBy);

    int updateLastSentAt(@Param("reminderId") Long reminderId, @Param("lastSentAt") Date lastSentAt,
            @Param("updateTime") Date updateTime);
}
