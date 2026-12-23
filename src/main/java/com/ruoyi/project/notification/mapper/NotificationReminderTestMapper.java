package com.ruoyi.project.notification.mapper;

import java.util.Date;
import org.apache.ibatis.annotations.Param;
import com.ruoyi.project.notification.domain.NotificationReminderTestMessage;

/**
 * 草稿测试发送记录 Mapper，与提醒系列/投递记录隔离。
 *
 * @author weishanHub
 */
public interface NotificationReminderTestMapper
{
    int insertTestMessage(NotificationReminderTestMessage message);

    NotificationReminderTestMessage selectByTokenHash(@Param("tokenHash") String tokenHash);

    int markSuccess(@Param("testId") Long testId, @Param("msgId") String msgId,
            @Param("sentAt") Date sentAt, @Param("expiresAt") Date expiresAt);

    int markFailure(@Param("testId") Long testId, @Param("errorMessage") String errorMessage,
            @Param("updateTime") Date updateTime);
}
