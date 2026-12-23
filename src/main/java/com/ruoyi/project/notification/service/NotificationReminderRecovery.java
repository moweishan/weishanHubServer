package com.ruoyi.project.notification.service;

import javax.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 提醒投递启动恢复；数据库尚未迁移时只告警，不阻断应用启动。
 *
 * @author weishanHub
 */
@Component
public class NotificationReminderRecovery
{
    private static final Logger log = LoggerFactory.getLogger(NotificationReminderRecovery.class);

    private final NotificationReminderSendService sendService;

    public NotificationReminderRecovery(NotificationReminderSendService sendService)
    {
        this.sendService = sendService;
    }

    @PostConstruct
    public void recover()
    {
        try
        {
            int count = sendService.recoverUnknownSending("服务重启，发送结果未知；下一次计划周期仍会尝试");
            if (count > 0)
            {
                log.warn("提醒启动恢复：已将 {} 条发送中投递标记为失败（结果未知）", count);
            }
        }
        catch (Exception e)
        {
            log.warn("提醒启动恢复未完成（数据库可能尚未迁移）：{}", e.getClass().getSimpleName());
        }
    }
}
