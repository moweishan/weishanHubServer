package com.ruoyi.project.notification.domain;

import java.util.Date;
import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * 测试发送的草稿预览记录，不属于任何提醒系列或确认轮次。
 *
 * @author weishanHub
 */
public class NotificationReminderTestMessage
{
    private Long testId;

    private Long ownerId;

    private Long channelId;

    private String title;

    private String detail;

    @JsonIgnore
    private String tokenHash;

    @JsonIgnore
    private String tokenCipher;

    private String detailBaseUrl;

    /** SUCCESS 后可只读预览；FAILED 无有效链接 */
    private String status;

    private String wecomMsgId;

    private String errorMessage;

    private Date sentAt;

    private Date expiresAt;

    private String createBy;

    private Date createTime;

    private Date updateTime;

    public Long getTestId() { return testId; }
    public void setTestId(Long testId) { this.testId = testId; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public Long getChannelId() { return channelId; }
    public void setChannelId(Long channelId) { this.channelId = channelId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
    public String getTokenHash() { return tokenHash; }
    public void setTokenHash(String tokenHash) { this.tokenHash = tokenHash; }
    public String getTokenCipher() { return tokenCipher; }
    public void setTokenCipher(String tokenCipher) { this.tokenCipher = tokenCipher; }
    public String getDetailBaseUrl() { return detailBaseUrl; }
    public void setDetailBaseUrl(String detailBaseUrl) { this.detailBaseUrl = detailBaseUrl; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getWecomMsgId() { return wecomMsgId; }
    public void setWecomMsgId(String wecomMsgId) { this.wecomMsgId = wecomMsgId; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public Date getSentAt() { return sentAt; }
    public void setSentAt(Date sentAt) { this.sentAt = sentAt; }
    public Date getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Date expiresAt) { this.expiresAt = expiresAt; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
}
