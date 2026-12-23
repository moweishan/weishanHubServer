package com.ruoyi.project.notification.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import javax.validation.ConstraintViolation;
import javax.validation.Validation;
import javax.validation.Validator;
import org.junit.jupiter.api.Test;
import com.ruoyi.project.notification.domain.NotificationReminderCreateRequest;

/**
 * 控制器 @Validated 回归：重复计划不要求 firstSendAt，否则会在进入服务层前被误拒。
 */
class NotificationReminderRequestValidationTest
{
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void recurringPlansWithoutFirstSendAtPassBeanValidation()
    {
        for (String type : new String[] { "DAILY", "WEEKDAYS", "WORKDAYS", "WEEKLY" })
        {
            NotificationReminderCreateRequest request = request(type);
            request.setScheduleTime("09:30");
            if ("WEEKLY".equals(type))
            {
                request.setScheduleDays(1 | 8);
            }
            Set<ConstraintViolation<NotificationReminderCreateRequest>> violations = validator.validate(request);
            assertTrue(violations.isEmpty(), type + " -> " + violations);
        }
    }

    @Test
    void invalidCommonFieldsAreStillRejectedByBeanValidation()
    {
        NotificationReminderCreateRequest request = request("WORKDAYS");
        request.setChannelId(null);
        request.setTitle(" ");
        request.setDetail(" ");
        request.setIntervalMinutes(1441);
        request.setScheduleTime("25:99");
        Set<ConstraintViolation<NotificationReminderCreateRequest>> violations = validator.validate(request);
        assertFalse(violations.isEmpty());
        assertTrue(violations.size() >= 4, "expected channel/title/detail/interval violations");
    }

    private NotificationReminderCreateRequest request(String type)
    {
        NotificationReminderCreateRequest request = new NotificationReminderCreateRequest();
        request.setChannelId(7L);
        request.setTitle("请求校验");
        request.setDetail("正文");
        request.setScheduleType(type);
        request.setIntervalMinutes(5);
        // 故意不设置 firstSendAt：只有 ONCE 才需要，由服务层按服务端时钟校验
        return request;
    }
}
