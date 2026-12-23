package com.ruoyi.project.notification.service;

import java.time.Clock;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import com.ruoyi.project.notification.config.NotificationProperties;
import com.ruoyi.project.notification.mapper.NotificationReminderMapper;

/**
 * 提醒周期扫描线程。只负责到期投递落库与派发，不开启全局 @EnableScheduling。
 *
 * @author weishanHub
 */
@Component
@ConditionalOnProperty(prefix = "notification.dispatch", name = "enabled", havingValue = "true", matchIfMissing = true)
public class NotificationReminderScheduler
{
    private static final Logger log = LoggerFactory.getLogger(NotificationReminderScheduler.class);

    private final NotificationReminderMapper reminderMapper;

    private final NotificationReminderOccurrenceService occurrenceService;

    private final NotificationReminderDispatchService dispatchService;

    private final NotificationProperties properties;

    private final Clock clock;

    private ScheduledExecutorService scheduler;

    private volatile long lastErrorLogTime;

    public NotificationReminderScheduler(NotificationReminderMapper reminderMapper,
            NotificationReminderOccurrenceService occurrenceService, NotificationReminderDispatchService dispatchService,
            NotificationProperties properties, @Qualifier("notificationClock") Clock clock)
    {
        this.reminderMapper = reminderMapper;
        this.occurrenceService = occurrenceService;
        this.dispatchService = dispatchService;
        this.properties = properties;
        this.clock = clock;
    }

    @PostConstruct
    public void start()
    {
        long interval = Math.max(500L, properties.getDispatch().getScanIntervalMs());
        ThreadFactory threadFactory = runnable -> {
            Thread thread = new Thread(runnable, "notification-reminder-scan");
            thread.setDaemon(true);
            return thread;
        };
        scheduler = Executors.newSingleThreadScheduledExecutor(threadFactory);
        scheduler.scheduleWithFixedDelay(this::safeScan, 3000L, interval, TimeUnit.MILLISECONDS);
    }

    void safeScan()
    {
        List<Long> dueIds = null;
        try
        {
            int batchSize = Math.max(1, properties.getDispatch().getBatchSize());
            dueIds = reminderMapper.selectDueReminderIds(Date.from(clock.instant()), batchSize);
        }
        catch (Exception e)
        {
            warnRateLimited("提醒到期查询失败：" + e.getClass().getSimpleName());
        }
        if (dueIds != null)
        {
            for (Long reminderId : dueIds)
            {
                try
                {
                    occurrenceService.materializeDue(reminderId);
                }
                catch (Exception e)
                {
                    // 单条提醒的锁冲突/坏数据不阻断本轮其他到期提醒和已有 PENDING 投递派发
                    warnRateLimited("提醒周期生成失败 reminderId=" + reminderId + "："
                            + e.getClass().getSimpleName());
                }
            }
        }
        try
        {
            dispatchService.scanPending();
        }
        catch (Exception e)
        {
            warnRateLimited("提醒待发送扫描失败：" + e.getClass().getSimpleName());
        }
    }

    private void warnRateLimited(String message)
    {
        long now = System.currentTimeMillis();
        if (now - lastErrorLogTime > 60000L)
        {
            lastErrorLogTime = now;
            log.warn(message);
        }
    }

    @PreDestroy
    public void stop()
    {
        if (scheduler != null)
        {
            scheduler.shutdownNow();
        }
    }
}
