-- 第一阶段人工介入：历史记录保持普通问题；部署新版后端前执行一次。
ALTER TABLE notification_question
  ADD COLUMN interaction_type varchar(24) NOT NULL DEFAULT 'QUESTION' COMMENT 'QUESTION/PLAN_REVIEW/APPROVAL' AFTER questions_json,
  ADD COLUMN context_json mediumtext DEFAULT NULL COMMENT '审批操作快照，不保存凭证' AFTER interaction_type;
