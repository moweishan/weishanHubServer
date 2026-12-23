package com.ruoyi.project.notification.controller;

import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.framework.aspectj.lang.annotation.Log;
import com.ruoyi.framework.aspectj.lang.enums.BusinessType;
import com.ruoyi.framework.web.controller.BaseController;
import com.ruoyi.framework.web.domain.AjaxResult;
import com.ruoyi.framework.web.page.TableDataInfo;
import com.ruoyi.project.notification.domain.NotificationReminder;
import com.ruoyi.project.notification.domain.NotificationReminderCreateRequest;
import com.ruoyi.project.notification.domain.NotificationReminderEditRequest;
import com.ruoyi.project.notification.domain.NotificationReminderDraftTestRequest;
import com.ruoyi.project.notification.service.NotificationChannelService;
import com.ruoyi.project.notification.service.NotificationReminderService;
import com.ruoyi.project.notification.service.NotificationReminderTestSendService;

/**
 * 后台定时提醒管理接口。普通用户只能看和取消自己创建的提醒，管理员可管理全部。
 *
 * @author weishanHub
 */
@RestController
@RequestMapping("/notification/reminder")
public class NotificationReminderController extends BaseController
{
    private final NotificationReminderService reminderService;

    private final NotificationChannelService channelService;

    private final NotificationReminderTestSendService testSendService;

    public NotificationReminderController(NotificationReminderService reminderService,
            NotificationChannelService channelService, NotificationReminderTestSendService testSendService)
    {
        this.reminderService = reminderService;
        this.channelService = channelService;
        this.testSendService = testSendService;
    }

    @PreAuthorize("@ss.hasPermi('notification:reminder:list')")
    @GetMapping("/list")
    public TableDataInfo list(NotificationReminder query)
    {
        startPage();
        List<NotificationReminder> list = reminderService.selectReminderList(query, getUserId(),
                SecurityUtils.isAdmin(getUserId()));
        return getDataTable(list);
    }

    @PreAuthorize("@ss.hasAnyPermi('notification:reminder:list,notification:reminder:add,notification:reminder:edit')")
    @GetMapping("/channel-options")
    public AjaxResult channelOptions()
    {
        return success(channelService.selectOptions());
    }

    @PreAuthorize("@ss.hasAnyPermi('notification:reminder:query,notification:reminder:edit')")
    @GetMapping("/{reminderId}")
    public AjaxResult getInfo(@PathVariable Long reminderId)
    {
        return success(reminderService.selectReminderDetail(reminderId, getUserId(),
                SecurityUtils.isAdmin(getUserId())));
    }

    @PreAuthorize("@ss.hasPermi('notification:reminder:add')")
    @Log(title = "定时提醒", businessType = BusinessType.INSERT, excludeParamNames = { "detail" })
    @PostMapping
    public AjaxResult add(@Validated @RequestBody NotificationReminderCreateRequest request)
    {
        return success(reminderService.create(request, getUserId(), getUsername()));
    }

    /**
     * 修改进行中重复提醒的计划、时刻、星期、间隔、渠道和内容；已送达链接保留原快照，当前轮后续催办及未来计划即时生效。
     */
    @PreAuthorize("@ss.hasPermi('notification:reminder:edit')")
    @Log(title = "定时提醒", businessType = BusinessType.UPDATE, excludeParamNames = { "detail" })
    @PutMapping("/{reminderId}")
    public AjaxResult edit(@PathVariable Long reminderId,
            @Validated @RequestBody NotificationReminderEditRequest request)
    {
        return success(reminderService.updateContent(reminderId, request, getUserId(), getUsername(),
                SecurityUtils.isAdmin(getUserId())));
    }

    /**
     * 对创建/编辑表单当前尚未保存的草稿真实发送测试消息；不保存提醒、不创建轮次、不改变原计划。
     */
    @PreAuthorize("@ss.hasAnyPermi('notification:reminder:add,notification:reminder:edit')")
    @Log(title = "定时提醒测试发送", businessType = BusinessType.OTHER, excludeParamNames = { "detail" })
    @PostMapping("/test-send")
    public AjaxResult testSend(@Validated @RequestBody NotificationReminderDraftTestRequest request)
    {
        return success(testSendService.sendDraft(request, getUserId(), getUsername()));
    }

    @PreAuthorize("@ss.hasPermi('notification:reminder:cancel')")
    @Log(title = "定时提醒", businessType = BusinessType.UPDATE)
    @PutMapping("/{reminderId}/cancel")
    public AjaxResult cancel(@PathVariable Long reminderId)
    {
        reminderService.cancel(reminderId, getUserId(), getUsername(), SecurityUtils.isAdmin(getUserId()));
        return success();
    }
}
