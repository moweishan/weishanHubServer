-- 进行中重复提醒全配置编辑、送达内容快照、草稿测试发送独立记录表及编辑权限。可重复执行，不覆盖业务数据。
SET NAMES utf8mb4;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder_delivery ADD COLUMN title_snapshot varchar(255) DEFAULT NULL COMMENT ''本次送达的标题快照'' AFTER detail_base_url',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder_delivery' AND column_name = 'title_snapshot');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder_delivery ADD COLUMN detail_snapshot mediumtext DEFAULT NULL COMMENT ''本次送达的正文快照'' AFTER title_snapshot',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder_delivery' AND column_name = 'detail_snapshot');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder_delivery ADD COLUMN delivery_kind varchar(16) NOT NULL DEFAULT ''REMINDER'' COMMENT ''REMINDER 正式投递 / TEST 手动测试'' AFTER detail_snapshot',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder_delivery' AND column_name = 'delivery_kind');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

START TRANSACTION;

-- 已有送达在首次升级时冻结为当时提醒的标题/正文；以后编辑只影响新送达。
UPDATE notification_reminder_delivery d
JOIN notification_reminder r ON r.reminder_id = d.reminder_id
SET d.title_snapshot = r.title, d.detail_snapshot = r.detail
WHERE d.title_snapshot IS NULL AND d.detail_snapshot IS NULL AND d.delivery_kind = 'REMINDER';

CREATE TABLE IF NOT EXISTS notification_reminder_test_message (
    test_id         bigint(20)      NOT NULL AUTO_INCREMENT COMMENT '草稿测试发送记录主键',
    owner_id        bigint(20)      NOT NULL COMMENT '发起测试的用户 ID',
    channel_id      bigint(20)      NOT NULL COMMENT '测试使用的通知渠道',
    title           varchar(200)    NOT NULL COMMENT '表单草稿标题',
    detail          mediumtext      NOT NULL COMMENT '表单草稿 Markdown 正文',
    token_hash      char(64)        NOT NULL COMMENT '只读预览票据 SHA-256',
    token_cipher    varchar(1024)   NOT NULL COMMENT '只读预览票据 AES-GCM 密文',
    detail_base_url varchar(500)    NOT NULL COMMENT '预览基地址快照',
    status          varchar(16)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUCCESS/FAILED',
    wecom_msg_id    varchar(128)             DEFAULT NULL COMMENT '企业微信消息 ID',
    error_message   varchar(1000)            DEFAULT NULL COMMENT '脱敏失败原因',
    sent_at         datetime                 DEFAULT NULL COMMENT '成功发送时间',
    expires_at      datetime                 DEFAULT NULL COMMENT '微信 UA 免登录只读预览截止时间',
    create_by       varchar(64)              DEFAULT '' COMMENT '创建者用户名',
    create_time     datetime                 DEFAULT NULL COMMENT '创建时间',
    update_time     datetime                 DEFAULT NULL COMMENT '更新时间',
    PRIMARY KEY (test_id),
    UNIQUE KEY uk_notification_reminder_test_token (token_hash),
    KEY idx_notification_reminder_test_owner (owner_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='提醒表单草稿测试发送只读预览';

SET @notification_reminder_menu_id = (
    SELECT menu_id FROM sys_menu
    WHERE parent_id = (SELECT menu_id FROM sys_menu WHERE parent_id = 0 AND path = 'notification' AND menu_type = 'M' ORDER BY menu_id LIMIT 1)
      AND path = 'reminder' AND menu_type = 'C'
    ORDER BY menu_id LIMIT 1
);

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, route_name, is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time, remark)
SELECT '修改提醒', @notification_reminder_menu_id, 4, '', NULL, '', 1, 0, 'F', '0', '0', 'notification:reminder:edit', '#', 'admin', SYSDATE(), '修改进行中重复提醒的计划、内容和渠道'
FROM DUAL
WHERE @notification_reminder_menu_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM sys_menu WHERE parent_id = @notification_reminder_menu_id AND perms = 'notification:reminder:edit'
);

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN sys_menu m ON m.parent_id = @notification_reminder_menu_id AND m.perms = 'notification:reminder:edit'
WHERE r.role_key = 'admin' AND r.status = '0' AND r.del_flag = '0'
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.role_id AND rm.menu_id = m.menu_id);

COMMIT;
