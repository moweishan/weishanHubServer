package com.ruoyi.project.notification.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.common.exception.ServiceException;

class NotificationQuestionValidatorTest
{
    private final ObjectMapper json = new ObjectMapper();
    private JsonNode parse(String text) throws Exception { return json.readTree(text); }
    private JsonNode questions() throws Exception
    {
        return parse("[{\"id\":\"q\",\"question\":\"choose\",\"options\":[{\"label\":\"A\"},{\"label\":\"B\"}]}]");
    }

    @Test
    void validatesBatchAndAllowsExplicitSkipOrCustom() throws Exception
    {
        NotificationQuestionValidator.questions(questions());
        JsonNode skip = parse("{\"answers\":[{\"id\":\"q\",\"selected\":[]}]}");
        assertEquals(skip, NotificationQuestionValidator.answer(questions(), skip));
        JsonNode custom = parse("{\"answers\":[{\"id\":\"q\",\"selected\":[],\"custom\":\"  answer  \"}]}");
        assertEquals("answer", NotificationQuestionValidator.answer(questions(), custom).path("answers").get(0).path("custom").asText());
    }

    @Test
    void rejectsUnknownLabelsIdsAndInvalidSingleSelection() throws Exception
    {
        for (String row : new String[] {"{\"id\":\"q\",\"selected\":[\"unknown\"]}",
                "{\"id\":\"wrong\",\"selected\":[\"A\"]}", "{\"id\":\"q\",\"selected\":[\"A\",\"B\"]}",
                "{\"id\":\"q\",\"selected\":[\"A\"],\"custom\":\"other\"}", "{\"id\":\"q\",\"selected\":[\"A\",\"A\"]}"})
        {
            JsonNode answer = parse("{\"answers\":[" + row + "]}");
            assertThrows(ServiceException.class, () -> NotificationQuestionValidator.answer(questions(), answer));
        }
    }

    @Test
    void rejectsDuplicateIdsAndOptionLabels() throws Exception
    {
        JsonNode duplicate = parse("[{\"id\":\"q\",\"question\":\"q\",\"options\":[{\"label\":\"A\"},{\"label\":\"A\"}]}]");
        assertThrows(ServiceException.class, () -> NotificationQuestionValidator.questions(duplicate));
    }

    @Test
    void approvalRequiresFixedDecisionAndPlanRequiresApprovalOrFeedback() throws Exception
    {
        JsonNode approval = parse("[{\"id\":\"approval\",\"question\":\"审批\",\"options\":[{\"label\":\"允许一次\"},{\"label\":\"拒绝\"}]}]");
        JsonNode context = parse("{\"toolName\":\"pwsh\",\"reason\":\"合成审批\",\"operation\":\"Get-ChildItem\",\"actionable\":true}");
        NotificationQuestionValidator.interaction("APPROVAL", approval, context);
        for (String label : new String[] {"允许一次", "拒绝"})
            NotificationQuestionValidator.answer("APPROVAL", approval, parse("{\"answers\":[{\"id\":\"approval\",\"selected\":[\"" + label + "\"]}]}"));
        for (String body : new String[] {"{\"answers\":[{\"id\":\"approval\",\"selected\":[]}]}",
                "{\"answers\":[{\"id\":\"approval\",\"selected\":[],\"custom\":\"允许\"}]}"})
            assertThrows(ServiceException.class, () -> NotificationQuestionValidator.answer("APPROVAL", approval, parse(body)));
        assertThrows(ServiceException.class, () -> NotificationQuestionValidator.interaction("APPROVAL", approval, null));
        ((com.fasterxml.jackson.databind.node.ObjectNode) context).put("actionable", false);
        assertThrows(ServiceException.class, () -> NotificationQuestionValidator.interaction("APPROVAL", approval, context));
        JsonNode plan = parse("[{\"id\":\"p\",\"question\":\"审阅\",\"detail\":\"# 计划\",\"intent\":{\"kind\":\"plan-review\",\"approve\":\"同意\"},\"options\":[{\"label\":\"同意\"}]}]");
        NotificationQuestionValidator.interaction("PLAN_REVIEW", plan, null);
        NotificationQuestionValidator.answer("PLAN_REVIEW", plan, parse("{\"answers\":[{\"id\":\"p\",\"selected\":[],\"custom\":\"请拆分步骤\"}]}"));
        assertThrows(ServiceException.class, () -> NotificationQuestionValidator.answer("PLAN_REVIEW", plan, parse("{\"answers\":[{\"id\":\"p\",\"selected\":[]}]}")));
        assertThrows(ServiceException.class, () -> NotificationQuestionValidator.interaction("OTHER", questions(), null));
    }

    @Test
    void approvalAcceptsCompleteOperationAndReasonWithoutSummaryLimits() throws Exception
    {
        JsonNode approval = parse("[{\"id\":\"approval\",\"question\":\"审批\",\"options\":[{\"label\":\"允许一次\"},{\"label\":\"拒绝\"}]}]");
        String operation = String.join("", java.util.Collections.nCopies(1500, "synthetic --password value;"));
        String reason = String.join("", java.util.Collections.nCopies(500, "完整申请原因"));
        com.fasterxml.jackson.databind.node.ObjectNode context = json.createObjectNode()
                .put("toolName", "pwsh").put("actionable", true).put("operation", "Get-ChildItem").put("reason", reason);
        NotificationQuestionValidator.interaction("APPROVAL", approval, context);
        context.put("operation", operation);
        NotificationQuestionValidator.interaction("APPROVAL", approval, context);
        assertEquals(operation, context.path("operation").asText());
        assertEquals(reason, context.path("reason").asText());
    }
}
