package com.ruoyi.project.notification.domain;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

/**
 * 工作日历例外新增/修改请求。
 *
 * @author weishanHub
 */
public class NotificationWorkdayRequest
{
    @NotBlank(message = "日期不能为空")
    @Pattern(regexp = "\\d{4}-\\d{2}-\\d{2}", message = "日期格式必须为 yyyy-MM-dd")
    private String workDate;

    @NotBlank(message = "日期类型不能为空")
    @Pattern(regexp = "HOLIDAY|WORKDAY", message = "日期类型只能是 HOLIDAY 或 WORKDAY")
    private String dayType;

    @Size(max = 100, message = "名称不能超过 100 个字符")
    private String label;

    public String getWorkDate()
    {
        return workDate;
    }

    public void setWorkDate(String workDate)
    {
        this.workDate = workDate;
    }

    public String getDayType()
    {
        return dayType;
    }

    public void setDayType(String dayType)
    {
        this.dayType = dayType;
    }

    public String getLabel()
    {
        return label;
    }

    public void setLabel(String label)
    {
        this.label = label;
    }
}
