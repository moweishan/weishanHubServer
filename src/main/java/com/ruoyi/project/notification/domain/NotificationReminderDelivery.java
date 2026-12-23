package com.ruoyi.project.notification.domain;

import java.util.Date;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 提醒的一个计划周期的投递记录。每次周期使用独立随机票据，成功发送后该票据免登录一小时。
 *
 * @author weishanHub
 */
@JsonIgnoreProperties({ "tokenHash", "tokenCipher", "claimToken", "detailBaseUrl", "titleSnapshot", "detailSnapshot" })
public class NotificationReminderDelivery
{
    private Long deliveryId;

    private Long reminderId;

    private Integer sequenceNo;

    private Integer roundNo;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date scheduledAt;

    @JsonIgnore
    private String tokenHash;

    @JsonIgnore
    private String tokenCipher;

    @JsonIgnore
    private String detailBaseUrl;

    /** 实际送达时的标题/正文快照；后续编辑只影响新投递，不改变旧链接内容 */
    @JsonIgnore
    private String titleSnapshot;

    @JsonIgnore
    private String detailSnapshot;

    /** REMINDER 正式计划投递；TEST 手动测试发送 */
    private String deliveryKind;

    /** PENDING / SENDING / SUCCESS / FAILED / CANCELLED */
    private String status;

    @JsonIgnore
    private String claimToken;

    private Integer attemptCount;

    private String errorMessage;

    private String wecomMsgId;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date sentAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date expiresAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date lastAttemptTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date updateTime;

    /** OPEN / CONFIRMED / SUPERSEDED，与传输状态 SUCCESS/FAILED 独立 */
    private String ackState;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date ackAt;

    private String ackVia;

    private String ackBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date supersededAt;

    public Long getDeliveryId()
    {
        return deliveryId;
    }

    public void setDeliveryId(Long deliveryId)
    {
        this.deliveryId = deliveryId;
    }

    public Long getReminderId()
    {
        return reminderId;
    }

    public void setReminderId(Long reminderId)
    {
        this.reminderId = reminderId;
    }

    public Integer getSequenceNo()
    {
        return sequenceNo;
    }

    public void setSequenceNo(Integer sequenceNo)
    {
        this.sequenceNo = sequenceNo;
    }

    public Date getScheduledAt()
    {
        return scheduledAt;
    }

    public void setScheduledAt(Date scheduledAt)
    {
        this.scheduledAt = scheduledAt;
    }

    public String getTokenHash()
    {
        return tokenHash;
    }

    public Integer getRoundNo()
    {
        return roundNo;
    }

    public void setRoundNo(Integer roundNo)
    {
        this.roundNo = roundNo;
    }

    public String getAckState()
    {
        return ackState;
    }

    public void setAckState(String ackState)
    {
        this.ackState = ackState;
    }

    public Date getAckAt()
    {
        return ackAt;
    }

    public void setAckAt(Date ackAt)
    {
        this.ackAt = ackAt;
    }

    public String getAckVia()
    {
        return ackVia;
    }

    public void setAckVia(String ackVia)
    {
        this.ackVia = ackVia;
    }

    public String getAckBy()
    {
        return ackBy;
    }

    public void setAckBy(String ackBy)
    {
        this.ackBy = ackBy;
    }

    public Date getSupersededAt()
    {
        return supersededAt;
    }

    public void setSupersededAt(Date supersededAt)
    {
        this.supersededAt = supersededAt;
    }

    public void setTokenHash(String tokenHash)
    {
        this.tokenHash = tokenHash;
    }

    public String getTokenCipher()
    {
        return tokenCipher;
    }

    public void setTokenCipher(String tokenCipher)
    {
        this.tokenCipher = tokenCipher;
    }

    public String getDetailBaseUrl()
    {
        return detailBaseUrl;
    }

    public void setDetailBaseUrl(String detailBaseUrl)
    {
        this.detailBaseUrl = detailBaseUrl;
    }

    public String getTitleSnapshot()
    {
        return titleSnapshot;
    }

    public void setTitleSnapshot(String titleSnapshot)
    {
        this.titleSnapshot = titleSnapshot;
    }

    public String getDetailSnapshot()
    {
        return detailSnapshot;
    }

    public void setDetailSnapshot(String detailSnapshot)
    {
        this.detailSnapshot = detailSnapshot;
    }

    public String getDeliveryKind()
    {
        return deliveryKind;
    }

    public void setDeliveryKind(String deliveryKind)
    {
        this.deliveryKind = deliveryKind;
    }

    public String getStatus()
    {
        return status;
    }

    public void setStatus(String status)
    {
        this.status = status;
    }

    public String getClaimToken()
    {
        return claimToken;
    }

    public void setClaimToken(String claimToken)
    {
        this.claimToken = claimToken;
    }

    public Integer getAttemptCount()
    {
        return attemptCount;
    }

    public void setAttemptCount(Integer attemptCount)
    {
        this.attemptCount = attemptCount;
    }

    public String getErrorMessage()
    {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage)
    {
        this.errorMessage = errorMessage;
    }

    public String getWecomMsgId()
    {
        return wecomMsgId;
    }

    public void setWecomMsgId(String wecomMsgId)
    {
        this.wecomMsgId = wecomMsgId;
    }

    public Date getSentAt()
    {
        return sentAt;
    }

    public void setSentAt(Date sentAt)
    {
        this.sentAt = sentAt;
    }

    public Date getExpiresAt()
    {
        return expiresAt;
    }

    public void setExpiresAt(Date expiresAt)
    {
        this.expiresAt = expiresAt;
    }

    public Date getLastAttemptTime()
    {
        return lastAttemptTime;
    }

    public void setLastAttemptTime(Date lastAttemptTime)
    {
        this.lastAttemptTime = lastAttemptTime;
    }

    public Date getCreateTime()
    {
        return createTime;
    }

    public void setCreateTime(Date createTime)
    {
        this.createTime = createTime;
    }

    public Date getUpdateTime()
    {
        return updateTime;
    }

    public void setUpdateTime(Date updateTime)
    {
        this.updateTime = updateTime;
    }
}
