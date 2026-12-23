package com.ruoyi.project.notification.mapper;

import java.util.Date;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ruoyi.project.notification.domain.NotificationWorkdayException;

/**
 * 法定工作日历例外 Mapper。
 *
 * @author weishanHub
 */
public interface NotificationWorkdayMapper
{
    List<NotificationWorkdayException> selectWorkdayList(@Param("year") Integer year);

    NotificationWorkdayException selectWorkdayByDate(@Param("workDate") String workDate);

    int insertWorkday(NotificationWorkdayException exception);

    int updateWorkday(@Param("workDate") String workDate, @Param("dayType") String dayType,
            @Param("label") String label, @Param("source") String source, @Param("updateBy") String updateBy,
            @Param("updateTime") Date updateTime);

    int deleteWorkday(@Param("workDate") String workDate);
}
