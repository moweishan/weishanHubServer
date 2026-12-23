package com.ruoyi.project.notification.domain;

import java.util.Date;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * 后台手工创建的循环确认提醒。
 *
 * <p>创建后内容与首次时间、间隔不可修改；进行中只允许接收人确认或创建者/管理员取消。</p>
 *
 * @author weishanHub
 */
public class NotificationReminder
{
    private Long reminderId;

    private Long channelId;

    private String channelName;

    private String channelRouteCode;

    @JsonIgnore
    private Long ownerId;

    private String title;

    private String detail;

    private Integer intervalMinutes;

    /** ONCE / DAILY / WEEKDAYS / WORKDAYS / WEEKLY */
    private String scheduleType;

    /** 重复计划的本地点时 HH:mm；一次性提醒为空 */
    private String scheduleTime;

    /** WEEKLY 的星期位掩码：周一=1 … 周日=64 */
    private Integer scheduleDays;

    /** 接单时解析的详情页基地址快照，该提醒的每次投递共用，后续修改设置不影响已创建提醒 */
    @JsonIgnore
    private String detailBaseUrl;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date firstSendAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date nextSendAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date lastSentAt;

    /** ACTIVE / CONFIRMED / CANCELLED */
    private String status;

    /** 已生成的投递序号，保证同一提醒每个周期至多生成一条投递 */
    @JsonIgnore
    private Integer deliverySeq;

    /** 当前确认轮次序号；每开始一次新的日历触发加一 */
    private Integer roundNo;

    /** 当前轮次状态：NONE / WAITING / CONFIRMED */
    private String roundState;

    /** 当前轮次名义触发时间，用于计算轮内重复与下一日历边界 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date roundScheduledAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date confirmedAt;

    /** WECHAT：微信/企微 UA 免登录；LOGIN：后台登录且具备查询权限 */
    private String confirmedVia;

    private String confirmedBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date cancelledAt;

    private String cancelledBy;

    private String createBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;

    private String updateBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date updateTime;

    public Long getReminderId()
    {
        return reminderId;
    }

    public void setReminderId(Long reminderId)
    {
        this.reminderId = reminderId;
    }

    public Long getChannelId()
    {
        return channelId;
    }

    public void setChannelId(Long channelId)
    {
        this.channelId = channelId;
    }

    public String getChannelName()
    {
        return channelName;
    }

    public void setChannelName(String channelName)
    {
        this.channelName = channelName;
    }

    public String getChannelRouteCode()
    {
        return channelRouteCode;
    }

    public void setChannelRouteCode(String channelRouteCode)
    {
        this.channelRouteCode = channelRouteCode;
    }

    public Long getOwnerId()
    {
        return ownerId;
    }

    public void setOwnerId(Long ownerId)
    {
        this.ownerId = ownerId;
    }

    public String getTitle()
    {
        return title;
    }

    public void setTitle(String title)
    {
        this.title = title;
    }

    public String getDetail()
    {
        return detail;
    }

    public void setDetail(String detail)
    {
        this.detail = detail;
    }

    public Integer getIntervalMinutes()
    {
        return intervalMinutes;
    }

    public void setIntervalMinutes(Integer intervalMinutes)
    {
        this.intervalMinutes = intervalMinutes;
    }

    public String getDetailBaseUrl()
    {
        return detailBaseUrl;
    }

    public String getScheduleType()
    {
        return scheduleType;
    }

    public void setScheduleType(String scheduleType)
    {
        this.scheduleType = scheduleType;
    }

    public String getScheduleTime()
    {
        return scheduleTime;
    }

    public void setScheduleTime(String scheduleTime)
    {
        this.scheduleTime = scheduleTime;
    }

    public Integer getScheduleDays()
    {
        return scheduleDays;
    }

    public void setScheduleDays(Integer scheduleDays)
    {
        this.scheduleDays = scheduleDays;
    }

    public void setDetailBaseUrl(String detailBaseUrl)
    {
        this.detailBaseUrl = detailBaseUrl;
    }

    public Date getFirstSendAt()
    {
        return firstSendAt;
    }

    public void setFirstSendAt(Date firstSendAt)
    {
        this.firstSendAt = firstSendAt;
    }

    public Date getNextSendAt()
    {
        return nextSendAt;
    }

    public void setNextSendAt(Date nextSendAt)
    {
        this.nextSendAt = nextSendAt;
    }

    public Date getLastSentAt()
    {
        return lastSentAt;
    }

    public void setLastSentAt(Date lastSentAt)
    {
        this.lastSentAt = lastSentAt;
    }

    public String getStatus()
    {
        return status;
    }

    public void setStatus(String status)
    {
        this.status = status;
    }

    public Integer getDeliverySeq()
    {
        return deliverySeq;
    }

    public Integer getRoundNo()
    {
        return roundNo;
    }

    public void setRoundNo(Integer roundNo)
    {
        this.roundNo = roundNo;
    }

    public String getRoundState()
    {
        return roundState;
    }

    public void setRoundState(String roundState)
    {
        this.roundState = roundState;
    }

    public Date getRoundScheduledAt()
    {
        return roundScheduledAt;
    }

    public void setRoundScheduledAt(Date roundScheduledAt)
    {
        this.roundScheduledAt = roundScheduledAt;
    }

    public void setDeliverySeq(Integer deliverySeq)
    {
        this.deliverySeq = deliverySeq;
    }

    public Date getConfirmedAt()
    {
        return confirmedAt;
    }

    public void setConfirmedAt(Date confirmedAt)
    {
        this.confirmedAt = confirmedAt;
    }

    public String getConfirmedVia()
    {
        return confirmedVia;
    }

    public void setConfirmedVia(String confirmedVia)
    {
        this.confirmedVia = confirmedVia;
    }

    public String getConfirmedBy()
    {
        return confirmedBy;
    }

    public void setConfirmedBy(String confirmedBy)
    {
        this.confirmedBy = confirmedBy;
    }

    public Date getCancelledAt()
    {
        return cancelledAt;
    }

    public void setCancelledAt(Date cancelledAt)
    {
        this.cancelledAt = cancelledAt;
    }

    public String getCancelledBy()
    {
        return cancelledBy;
    }

    public void setCancelledBy(String cancelledBy)
    {
        this.cancelledBy = cancelledBy;
    }

    public String getCreateBy()
    {
        return createBy;
    }

    public void setCreateBy(String createBy)
    {
        this.createBy = createBy;
    }

    public Date getCreateTime()
    {
        return createTime;
    }

    public void setCreateTime(Date createTime)
    {
        this.createTime = createTime;
    }

    public String getUpdateBy()
    {
        return updateBy;
    }

    public void setUpdateBy(String updateBy)
    {
        this.updateBy = updateBy;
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
