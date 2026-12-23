package com.ruoyi.project.notification.service;

import java.time.Clock;
import java.util.Date;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import com.ruoyi.common.constant.HttpStatus;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.project.notification.domain.NotificationAccessContext;
import com.ruoyi.project.notification.domain.NotificationChannel;
import com.ruoyi.project.notification.domain.NotificationDetailResult;
import com.ruoyi.project.notification.domain.NotificationPublicView;
import com.ruoyi.project.notification.domain.NotificationRecord;
import com.ruoyi.project.notification.domain.NotificationRecordChannel;
import com.ruoyi.project.notification.domain.NotificationReminderDraftTestRequest;
import com.ruoyi.project.notification.domain.NotificationReminderTestMessage;
import com.ruoyi.project.notification.domain.NotificationReminderTestResponse;
import com.ruoyi.project.notification.domain.NotificationSendResult;
import com.ruoyi.project.notification.mapper.NotificationChannelMapper;
import com.ruoyi.project.notification.mapper.NotificationReminderTestMapper;

/**
 * 表单当前草稿的测试发送与只读预览。
 *
 * <p>不使用任何提醒主体、轮次或正式投递行：只保存一份独立测试记录，真实发送带【测试】标识的卡片，
 * 预览链接自成功发送起一小时支持微信 UA 免登录或具备通知查询权限的后台账号只读查看。
 * 测试发送成功/失败都不会改变提醒计划、催办、确认状态或最近送达时间。</p>
 *
 * @author weishanHub
 */
@Service
public class NotificationReminderTestSendService
{
    public static final String TEST_SUMMARY = "这是一条测试消息，点击只读预览；无需确认，不影响任何提醒计划。";

    private static final long EXPIRE_MILLIS = 60L * 60L * 1000L;

    private static final String TEST_PREFIX = "【测试】";

    private final NotificationReminderTestMapper testMapper;

    private final NotificationChannelMapper channelMapper;

    private final NotificationCryptoService cryptoService;

    private final NotificationKeyService keyService;

    private final NotificationSenderFactory senderFactory;

    private final NotificationUrlService urlService;

    private final Clock clock;

    public NotificationReminderTestSendService(NotificationReminderTestMapper testMapper,
            NotificationChannelMapper channelMapper, NotificationCryptoService cryptoService,
            NotificationKeyService keyService, NotificationSenderFactory senderFactory,
            NotificationUrlService urlService, @Qualifier("notificationClock") Clock clock)
    {
        this.testMapper = testMapper;
        this.channelMapper = channelMapper;
        this.cryptoService = cryptoService;
        this.keyService = keyService;
        this.senderFactory = senderFactory;
        this.urlService = urlService;
        this.clock = clock;
    }

    public NotificationReminderTestResponse sendDraft(NotificationReminderDraftTestRequest request, Long ownerId,
            String username)
    {
        String title = StringUtils.trimToEmpty(request == null ? null : request.getTitle());
        String detail = request == null ? null : request.getDetail();
        if (StringUtils.isBlank(title) || title.length() > 200)
        {
            throw new ServiceException("提醒标题不能为空且不能超过 200 个字符", 400);
        }
        if (StringUtils.isBlank(detail) || detail.length() > 100000)
        {
            throw new ServiceException("提醒内容不能为空且不能超过 100000 个字符", 400);
        }
        if (request.getChannelId() == null)
        {
            throw new ServiceException("请选择通知渠道", 400);
        }
        NotificationChannel channel = channelMapper.selectChannelById(request.getChannelId());
        if (channel == null || !"0".equals(channel.getEnabled()))
        {
            throw new ServiceException("所选通知渠道不存在或已停用", 400);
        }
        if (StringUtils.isBlank(channel.getSecretCipher()))
        {
            throw new ServiceException("所选通知渠道未配置 Secret，无法测试发送", 400);
        }
        if (!senderFactory.supports(channel.getProvider()))
        {
            throw new ServiceException("不支持的通知渠道类型：" + channel.getProvider(), 400);
        }
        cryptoService.requireAvailable();
        String baseUrl = urlService.resolveBaseUrl();
        Date now = Date.from(clock.instant());
        String token = keyService.generateDetailToken();

        NotificationReminderTestMessage message = new NotificationReminderTestMessage();
        message.setOwnerId(ownerId);
        message.setChannelId(channel.getChannelId());
        message.setTitle(title);
        message.setDetail(detail);
        message.setTokenHash(keyService.sha256Hex(token));
        message.setTokenCipher(cryptoService.encrypt(token));
        message.setDetailBaseUrl(baseUrl);
        message.setCreateBy(username);
        message.setCreateTime(now);
        message.setUpdateTime(now);
        if (testMapper.insertTestMessage(message) != 1 || message.getTestId() == null)
        {
            throw new ServiceException("测试发送记录保存失败", 500);
        }

        NotificationSendResult result;
        try
        {
            NotificationRecord record = new NotificationRecord();
            record.setMessageType("CARD");
            record.setTitle(prefixTitle(title));
            record.setSummary(TEST_SUMMARY);
            record.setDetail(TEST_PREFIX + "这是一条测试消息，无需确认，不会改变正式提醒计划。\n\n" + detail);
            String plainSecret = cryptoService.decrypt(channel.getSecretCipher());
            String detailUrl = urlService.buildDetailUrl(baseUrl, token);
            result = senderFactory.get(channel.getProvider()).send(record, buildChannel(channel), plainSecret, detailUrl);
        }
        catch (RuntimeException e)
        {
            result = NotificationSendResult.failure("发送异常，结果未知");
        }
        if (result == null)
        {
            result = NotificationSendResult.failure("发送结果为空，结果未知");
        }
        if (result.isSuccess())
        {
            Date sentAt = Date.from(clock.instant());
            if (testMapper.markSuccess(message.getTestId(), result.getMessageId(), sentAt,
                    new Date(sentAt.getTime() + EXPIRE_MILLIS)) != 1)
            {
                return new NotificationReminderTestResponse(false, "FAILED", "平台已接受测试消息，但记录保存失败",
                        message.getTestId());
            }
            return new NotificationReminderTestResponse(true, "SUCCESS", "测试消息已发送，点击消息可只读预览", message.getTestId());
        }
        String error = safe(result.getErrorMessage());
        testMapper.markFailure(message.getTestId(), error, now);
        return new NotificationReminderTestResponse(false, "FAILED", error, message.getTestId());
    }

    /**
     * 测试草稿只读预览：每次读取都检查发送成功、服务端时间/UA 或登录权限；没有确认入口。
     */
    public NotificationDetailResult loadPreview(String token, NotificationAccessContext context)
    {
        if (!keyService.isDetailTokenFormat(token))
        {
            return NotificationDetailResult.error(HttpStatus.NOT_FOUND, "通知不存在或链接已失效");
        }
        NotificationReminderTestMessage message = testMapper.selectByTokenHash(keyService.sha256Hex(token));
        if (message == null || !"SUCCESS".equals(message.getStatus())
                || message.getSentAt() == null || message.getExpiresAt() == null)
        {
            return NotificationDetailResult.error(HttpStatus.NOT_FOUND, "通知不存在或链接已失效");
        }
        Date now = Date.from(clock.instant());
        boolean within = now.before(message.getExpiresAt());
        boolean wechatView = context != null && within && NotificationAccessPolicy.isWeChatUserAgent(context.getUserAgent());
        boolean canLoginView = context != null && context.isAuthenticated() && context.isHasQueryPermission();
        if (!wechatView && !canLoginView)
        {
            if (context == null || !context.isAuthenticated())
            {
                return NotificationDetailResult.error(HttpStatus.UNAUTHORIZED, "该链接需要登录后查看");
            }
            return NotificationDetailResult.error(HttpStatus.FORBIDDEN, "没有查看通知详情的权限");
        }
        NotificationPublicView view = new NotificationPublicView();
        view.setTitle(message.getTitle());
        view.setSummary(TEST_SUMMARY);
        view.setDetail(message.getDetail());
        view.setMessageType("CARD");
        view.setSentAt(message.getSentAt());
        view.setExpiresAt(message.getExpiresAt());
        view.setServerTime(now);
        view.setExpired(!within);
        view.setAccessMode(canLoginView ? "LOGIN" : "WECHAT");
        view.setPreview(true);
        return NotificationDetailResult.ok(view);
    }

    private String prefixTitle(String title)
    {
        String value = TEST_PREFIX + title;
        return value.length() > 200 ? value.substring(0, 200) : value;
    }

    private NotificationRecordChannel buildChannel(NotificationChannel channel)
    {
        NotificationRecordChannel snapshot = new NotificationRecordChannel();
        snapshot.setChannelId(channel.getChannelId());
        snapshot.setRouteCode(channel.getRouteCode());
        snapshot.setChannelName(channel.getChannelName());
        snapshot.setProvider(channel.getProvider());
        snapshot.setCorpId(channel.getCorpId());
        snapshot.setAgentId(channel.getAgentId());
        snapshot.setToUser(channel.getToUser());
        snapshot.setSecretCipher(channel.getSecretCipher());
        return snapshot;
    }

    private String safe(String message)
    {
        String value = StringUtils.isBlank(message) ? "测试发送失败" : message.replace('\r', ' ').replace('\n', ' ').trim();
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
