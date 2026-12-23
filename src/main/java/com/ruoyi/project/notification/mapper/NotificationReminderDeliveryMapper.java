package com.ruoyi.project.notification.mapper;

import java.util.Date;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ruoyi.project.notification.domain.NotificationReminderDelivery;

/**
 * 提醒周期投递记录 Mapper。每次计划周期独立成行，不复用普通通知的记录表。
 *
 * @author weishanHub
 */
public interface NotificationReminderDeliveryMapper
{
    int insertDelivery(NotificationReminderDelivery delivery);

    int insertTestDelivery(NotificationReminderDelivery delivery);

    Integer selectMinSequenceNo(@Param("reminderId") Long reminderId);

    NotificationReminderDelivery selectDeliveryById(Long deliveryId);

    /** 当前读并加行锁，用于取得提醒主体锁后读到编辑已刷新的内容快照 */
    NotificationReminderDelivery selectDeliveryByIdForUpdate(Long deliveryId);

    NotificationReminderDelivery selectDeliveryByTokenHash(String tokenHash);

    List<NotificationReminderDelivery> selectDeliveriesByReminderId(@Param("reminderId") Long reminderId,
            @Param("limit") int limit);

    List<Long> selectPendingDeliveryIds(@Param("limit") int limit);

    int claimDelivery(@Param("deliveryId") Long deliveryId, @Param("claimToken") String claimToken,
            @Param("now") Date now);

    int markDeliverySuccess(@Param("deliveryId") Long deliveryId, @Param("claimToken") String claimToken,
            @Param("msgId") String msgId, @Param("sentAt") Date sentAt, @Param("expiresAt") Date expiresAt);

    int markDeliveryFailed(@Param("deliveryId") Long deliveryId, @Param("claimToken") String claimToken,
            @Param("errorMessage") String errorMessage, @Param("now") Date now);

    int markDeliveryCancelled(@Param("deliveryId") Long deliveryId, @Param("claimToken") String claimToken,
            @Param("now") Date now);

    int cancelPendingByReminder(@Param("reminderId") Long reminderId, @Param("now") Date now);

    int confirmRoundDeliveries(@Param("reminderId") Long reminderId, @Param("roundNo") Integer roundNo,
            @Param("ackAt") Date ackAt, @Param("ackVia") String ackVia, @Param("ackBy") String ackBy);

    int supersedeOpenBeforeRound(@Param("reminderId") Long reminderId, @Param("roundNo") Integer roundNo,
            @Param("now") Date now);

    /**
     * 当前轮尚未发出的 PENDING/SENDING 尝试改用编辑后的内容快照，已结束投递不追溯。
     */
    int refreshOpenAttemptSnapshots(@Param("reminderId") Long reminderId, @Param("roundNo") Integer roundNo,
            @Param("title") String title, @Param("detail") String detail, @Param("now") Date now);

    int recoverSending(@Param("errorMessage") String errorMessage, @Param("now") Date now);
}
