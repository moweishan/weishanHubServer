package com.ruoyi.project.notification.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.ruoyi.framework.aspectj.lang.annotation.Log;
import com.ruoyi.framework.aspectj.lang.enums.BusinessType;
import com.ruoyi.framework.web.controller.BaseController;
import com.ruoyi.framework.web.domain.AjaxResult;
import com.ruoyi.project.notification.domain.NotificationWorkdayRequest;
import com.ruoyi.project.notification.service.NotificationWorkdayService;

/**
 * 法定工作日历维护。仅具有工作日历权限的后台账号可读写。
 *
 * @author weishanHub
 */
@RestController
@RequestMapping("/notification/workday")
public class NotificationWorkdayController extends BaseController
{
    private final NotificationWorkdayService workdayService;

    public NotificationWorkdayController(NotificationWorkdayService workdayService)
    {
        this.workdayService = workdayService;
    }

    @PreAuthorize("@ss.hasPermi('notification:workday:list')")
    @GetMapping("/list")
    public AjaxResult list(@RequestParam(required = false) Integer year)
    {
        return success(workdayService.selectWorkdayList(year));
    }

    @PreAuthorize("@ss.hasPermi('notification:workday:edit')")
    @Log(title = "工作日历", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@Validated @RequestBody NotificationWorkdayRequest request)
    {
        return success(workdayService.add(request, getUsername()));
    }

    @PreAuthorize("@ss.hasPermi('notification:workday:edit')")
    @Log(title = "工作日历", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@Validated @RequestBody NotificationWorkdayRequest request)
    {
        return success(workdayService.update(request, getUsername()));
    }

    @PreAuthorize("@ss.hasPermi('notification:workday:edit')")
    @Log(title = "工作日历", businessType = BusinessType.DELETE)
    @DeleteMapping("/{workDate}")
    public AjaxResult remove(@PathVariable String workDate)
    {
        workdayService.delete(workDate, getUsername());
        return success();
    }
}
