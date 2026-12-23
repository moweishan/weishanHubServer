-- 后台手工定时提醒、每次周期投递记录、通知中心菜单及按钮权限。
-- 适用于已执行通知中心迁移的业务库；全部语句可重复执行，只新增对象，不修改普通通知数据。
SET NAMES utf8mb4;
START TRANSACTION;

CREATE TABLE IF NOT EXISTS notification_reminder (
    reminder_id         bigint(20)      NOT NULL AUTO_INCREMENT COMMENT '提醒主键',
    channel_id          bigint(20)      NOT NULL COMMENT '创建时选择的通知渠道',
    channel_name        varchar(100)    NOT NULL COMMENT '创建时渠道名称快照',
    channel_route_code  varchar(64)     NOT NULL COMMENT '创建时路径编码快照',
    owner_id            bigint(20)      NOT NULL COMMENT '创建者用户 ID',
    title               varchar(200)    NOT NULL COMMENT '提醒标题',
    detail              mediumtext      NOT NULL COMMENT '提醒正文 Markdown',
    interval_minutes    int(11)         NOT NULL COMMENT '未确认时重复间隔，1-1440 分钟',
    detail_base_url     varchar(500)    NOT NULL COMMENT '创建时详情页基地址快照',
    first_send_at       datetime        NOT NULL COMMENT '首次发送时间',
    next_send_at        datetime                 DEFAULT NULL COMMENT '下一计划周期；结束提醒为空',
    last_sent_at        datetime                 DEFAULT NULL COMMENT '最近一次成功送达时间',
    status              varchar(16)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/CONFIRMED/CANCELLED',
    delivery_seq        int(11)         NOT NULL DEFAULT 0 COMMENT '已生成的投递序号',
    confirmed_at        datetime                 DEFAULT NULL COMMENT '首次确认时间',
    confirmed_via       varchar(16)              DEFAULT NULL COMMENT '首次确认入口：WECHAT/LOGIN',
    confirmed_by        varchar(64)              DEFAULT NULL COMMENT '登录确认用户名；微信免登录为空',
    cancelled_at        datetime                 DEFAULT NULL COMMENT '取消时间',
    cancelled_by        varchar(64)              DEFAULT NULL COMMENT '取消人用户名',
    create_by           varchar(64)              DEFAULT '' COMMENT '创建者用户名',
    create_time         datetime                 DEFAULT NULL COMMENT '创建时间',
    update_by           varchar(64)              DEFAULT '' COMMENT '更新者',
    update_time         datetime                 DEFAULT NULL COMMENT '更新时间',
    PRIMARY KEY (reminder_id),
    KEY idx_notification_reminder_due (status, next_send_at),
    KEY idx_notification_reminder_owner (owner_id, create_time),
    KEY idx_notification_reminder_channel (channel_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='定时确认提醒';

CREATE TABLE IF NOT EXISTS notification_reminder_delivery (
    delivery_id         bigint(20)      NOT NULL AUTO_INCREMENT COMMENT '投递主键',
    reminder_id         bigint(20)      NOT NULL COMMENT '所属提醒',
    sequence_no         int(11)         NOT NULL COMMENT '提醒内递增周期序号',
    scheduled_at        datetime        NOT NULL COMMENT '计划发送时间',
    token_hash          char(64)        NOT NULL COMMENT '本次详情票据 SHA-256',
    token_cipher        varchar(1024)   NOT NULL COMMENT '本次详情票据 AES-GCM 密文',
    detail_base_url     varchar(500)    NOT NULL COMMENT '本次链接使用的基地址快照',
    status              varchar(16)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SENDING/SUCCESS/FAILED/CANCELLED',
    claim_token         varchar(64)              DEFAULT NULL COMMENT '发送领取令牌',
    attempt_count       int(11)         NOT NULL DEFAULT 0 COMMENT '发送尝试次数',
    error_message       varchar(1000)            DEFAULT NULL COMMENT '脱敏失败原因',
    wecom_msg_id        varchar(128)             DEFAULT NULL COMMENT '企业微信消息 ID',
    sent_at             datetime                 DEFAULT NULL COMMENT '本次成功送达时间',
    expires_at          datetime                 DEFAULT NULL COMMENT '本次免登录截止时间 = sent_at + 1 小时',
    last_attempt_time   datetime                 DEFAULT NULL COMMENT '最近尝试时间',
    create_time         datetime                 DEFAULT NULL COMMENT '创建时间',
    update_time         datetime                 DEFAULT NULL COMMENT '更新时间',
    PRIMARY KEY (delivery_id),
    UNIQUE KEY uk_notification_reminder_delivery_seq (reminder_id, sequence_no),
    UNIQUE KEY uk_notification_reminder_delivery_token (token_hash),
    KEY idx_notification_reminder_delivery_pending (status, delivery_id),
    KEY idx_notification_reminder_delivery_reminder (reminder_id, sequence_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='定时提醒周期投递记录';

SET @notification_menu_id = (
    SELECT menu_id FROM sys_menu
    WHERE parent_id = 0 AND path = 'notification' AND menu_type = 'M'
    ORDER BY menu_id LIMIT 1
);

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, route_name,
     is_frame, is_cache, menu_type, visible, status, perms, icon,
     create_by, create_time, remark)
SELECT '定时提醒', @notification_menu_id, 4, 'reminder', 'notification/reminder/index', 'NotificationReminder',
       1, 1, 'C', '0', '0', 'notification:reminder:list', 'bell',
       'admin', SYSDATE(), '定时确认提醒'
FROM DUAL
WHERE @notification_menu_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM sys_menu WHERE parent_id = @notification_menu_id AND path = 'reminder' AND menu_type = 'C'
);

SET @notification_reminder_menu_id = (
    SELECT menu_id FROM sys_menu
    WHERE parent_id = @notification_menu_id AND path = 'reminder' AND menu_type = 'C'
    ORDER BY menu_id LIMIT 1
);

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, route_name,
     is_frame, is_cache, menu_type, visible, status, perms, icon,
     create_by, create_time, remark)
SELECT '提醒详情', @notification_reminder_menu_id, 1, '', NULL, '',
       1, 0, 'F', '0', '0', 'notification:reminder:query', '#',
       'admin', SYSDATE(), ''
FROM DUAL
WHERE @notification_reminder_menu_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM sys_menu WHERE parent_id = @notification_reminder_menu_id AND perms = 'notification:reminder:query'
);

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, route_name,
     is_frame, is_cache, menu_type, visible, status, perms, icon,
     create_by, create_time, remark)
SELECT '新增提醒', @notification_reminder_menu_id, 2, '', NULL, '',
       1, 0, 'F', '0', '0', 'notification:reminder:add', '#',
       'admin', SYSDATE(), ''
FROM DUAL
WHERE @notification_reminder_menu_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM sys_menu WHERE parent_id = @notification_reminder_menu_id AND perms = 'notification:reminder:add'
);

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, route_name,
     is_frame, is_cache, menu_type, visible, status, perms, icon,
     create_by, create_time, remark)
SELECT '取消提醒', @notification_reminder_menu_id, 3, '', NULL, '',
       1, 0, 'F', '0', '0', 'notification:reminder:cancel', '#',
       'admin', SYSDATE(), ''
FROM DUAL
WHERE @notification_reminder_menu_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM sys_menu WHERE parent_id = @notification_reminder_menu_id AND perms = 'notification:reminder:cancel'
);

-- 只给启用且未删除的管理员角色补授新增对象，不修改其他角色已有授权。
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN sys_menu m ON m.menu_id = @notification_reminder_menu_id
    OR m.parent_id = @notification_reminder_menu_id
WHERE r.role_key = 'admin' AND r.status = '0' AND r.del_flag = '0'
  AND NOT EXISTS (
      SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.role_id AND rm.menu_id = m.menu_id
  );

COMMIT;
