package com.ruoyi.project.notification.service;

import java.time.Clock;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import com.ruoyi.project.notification.config.NotificationProperties;
import com.ruoyi.project.notification.mapper.NotificationReminderDeliveryMapper;

/**
 * 提醒投递领取与派发。领取是独立的已提交事务；真正发送在持有提醒主体行锁的事务中执行。
 *
 * <p>每次计划周期是一条独立的 PENDING 投递。失败只落本次失败，不重试同一条；下一周期由调度器
 * 新建投递继续尝试。确认或取消后 PENDING 被作废，已领取的在途投递与终态迁移按主体行锁串行。</p>
 *
 * @author weishanHub
 */
@Service
public class NotificationReminderDispatchService
{
    private static final Logger log = LoggerFactory.getLogger(NotificationReminderDispatchService.class);

    /** 企业微信 textcard 的固定提示；详细 Markdown 只放在公共确认页。 */
    public static final String CARD_SUMMARY = "请打开详情确认收到提醒；未确认将继续提醒。";

    private final NotificationReminderDeliveryMapper deliveryMapper;

    private final NotificationCryptoService cryptoService;

    private final NotificationKeyService keyService;

    private final NotificationReminderSendService sendService;

    private final NotificationProperties properties;

    private final Clock clock;

    private final TaskExecutor sendExecutor;

    private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();

    public NotificationReminderDispatchService(NotificationReminderDeliveryMapper deliveryMapper,
            NotificationCryptoService cryptoService, NotificationKeyService keyService,
            NotificationReminderSendService sendService, NotificationProperties properties,
            @Qualifier("notificationClock") Clock clock,
            @Qualifier("notificationSendExecutor") TaskExecutor sendExecutor)
    {
        this.deliveryMapper = deliveryMapper;
        this.cryptoService = cryptoService;
        this.keyService = keyService;
        this.sendService = sendService;
        this.properties = properties;
        this.clock = clock;
        this.sendExecutor = sendExecutor;
    }

    public void scanPending()
    {
        int batchSize = Math.max(1, properties.getDispatch().getBatchSize());
        List<Long> deliveryIds = deliveryMapper.selectPendingDeliveryIds(batchSize);
        if (deliveryIds == null || deliveryIds.isEmpty())
        {
            return;
        }
        for (Long deliveryId : deliveryIds)
        {
            if (!inFlight.add(deliveryId))
            {
                continue;
            }
            try
            {
                sendExecutor.execute(() -> {
                    try
                    {
                        dispatchDelivery(deliveryId);
                    }
                    finally
                    {
                        inFlight.remove(deliveryId);
                    }
                });
            }
            catch (RuntimeException e)
            {
                inFlight.remove(deliveryId);
                log.warn("提醒发送任务提交失败，待发送记录保留到下一轮扫描：{}", e.getClass().getSimpleName());
                break;
            }
        }
    }

    public void dispatchDelivery(Long deliveryId)
    {
        if (!cryptoService.isAvailable())
        {
            return;
        }
        String claimToken = keyService.generateClaimToken();
        Date now = Date.from(clock.instant());
        // 单条自动提交的条件更新：SENDING 已落库后，即使后续事务失败也不会自动重发同一次已领取投递
        if (deliveryMapper.claimDelivery(deliveryId, claimToken, now) != 1)
        {
            return;
        }
        try
        {
            sendService.sendClaimed(deliveryId, claimToken);
        }
        catch (RuntimeException e)
        {
            log.warn("提醒投递发送事务异常：{}", e.getClass().getSimpleName());
            try
            {
                sendService.failClaimed(deliveryId, claimToken, "发送异常，结果未知");
            }
            catch (RuntimeException compensationError)
            {
                log.warn("提醒投递补偿落库失败：{}", compensationError.getClass().getSimpleName());
            }
        }
    }
}
