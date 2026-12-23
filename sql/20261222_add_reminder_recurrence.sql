-- 定时提醒重复计划、按轮次确认/替代、中国大陆法定工作日历及后台维护权限。
-- 在已执行 20261222_add_notification_reminder.sql 后按需执行；只新增字段、表、菜单及兼容回填。
SET NAMES utf8mb4;

-- ----------------------------
-- 提醒主体：计划规则与当前轮次
-- ----------------------------
SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder ADD COLUMN schedule_type varchar(16) NOT NULL DEFAULT ''ONCE'' COMMENT ''ONCE/DAILY/WEEKDAYS/WORKDAYS/WEEKLY'' AFTER interval_minutes',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder' AND column_name = 'schedule_type');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder ADD COLUMN schedule_time varchar(5) DEFAULT NULL COMMENT ''重复计划北京时间 HH:mm'' AFTER schedule_type',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder' AND column_name = 'schedule_time');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder ADD COLUMN schedule_days tinyint unsigned DEFAULT NULL COMMENT ''WEEKLY 星期位掩码 周一=1 ... 周日=64'' AFTER schedule_time',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder' AND column_name = 'schedule_days');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder ADD COLUMN round_no int(11) NOT NULL DEFAULT 0 COMMENT ''当前确认轮次序号'' AFTER delivery_seq',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder' AND column_name = 'round_no');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder ADD COLUMN round_state varchar(16) NOT NULL DEFAULT ''NONE'' COMMENT ''NONE/WAITING/CONFIRMED'' AFTER round_no',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder' AND column_name = 'round_state');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder ADD COLUMN round_scheduled_at datetime DEFAULT NULL COMMENT ''当前轮次名义触发时间'' AFTER round_state',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder' AND column_name = 'round_scheduled_at');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ----------------------------
-- 每次送达：所属轮次、独立确认/替代状态
-- ----------------------------
SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder_delivery ADD COLUMN round_no int(11) NOT NULL DEFAULT 0 COMMENT ''所属确认轮次'' AFTER sequence_no',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder_delivery' AND column_name = 'round_no');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder_delivery ADD COLUMN ack_state varchar(16) NOT NULL DEFAULT ''OPEN'' COMMENT ''OPEN/CONFIRMED/SUPERSEDED'' AFTER status',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder_delivery' AND column_name = 'ack_state');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder_delivery ADD COLUMN ack_at datetime DEFAULT NULL COMMENT ''本轮确认时间'' AFTER ack_state',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder_delivery' AND column_name = 'ack_at');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder_delivery ADD COLUMN ack_via varchar(16) DEFAULT NULL COMMENT ''确认入口 WECHAT/LOGIN'' AFTER ack_at',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder_delivery' AND column_name = 'ack_via');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder_delivery ADD COLUMN ack_by varchar(64) DEFAULT NULL COMMENT ''登录确认用户名'' AFTER ack_via',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder_delivery' AND column_name = 'ack_by');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder_delivery ADD COLUMN superseded_at datetime DEFAULT NULL COMMENT ''被下一轮替代时间'' AFTER ack_by',
    'SELECT 1') FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder_delivery' AND column_name = 'superseded_at');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification_reminder_delivery ADD KEY idx_reminder_delivery_round_ack (reminder_id, round_no, ack_state)',
    'SELECT 1') FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'notification_reminder_delivery' AND index_name = 'idx_reminder_delivery_round_ack');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

START TRANSACTION;

-- 旧数据只有一次性提醒，整体确认语义映射为第 0 轮。条件只命中仍是初始值的旧记录，不回写新轮次。
UPDATE notification_reminder
SET round_state = CASE
        WHEN status = 'CONFIRMED' THEN 'CONFIRMED'
        WHEN status = 'ACTIVE' AND delivery_seq > 0 THEN 'WAITING'
        ELSE 'NONE' END,
    round_scheduled_at = CASE WHEN status = 'ACTIVE' AND delivery_seq > 0 THEN first_send_at ELSE NULL END
WHERE schedule_type = 'ONCE' AND round_no = 0 AND round_state = 'NONE';

UPDATE notification_reminder_delivery d
JOIN notification_reminder r ON r.reminder_id = d.reminder_id
SET d.ack_state = 'CONFIRMED', d.ack_at = r.confirmed_at, d.ack_via = r.confirmed_via, d.ack_by = r.confirmed_by
WHERE r.status = 'CONFIRMED' AND r.round_no = 0 AND d.round_no = 0 AND d.status = 'SUCCESS' AND d.ack_state = 'OPEN';

-- ----------------------------
-- 法定工作日历例外
-- ----------------------------
CREATE TABLE IF NOT EXISTS notification_workday_exception (
    work_date       date            NOT NULL COMMENT '公历日期',
    day_type        varchar(16)     NOT NULL COMMENT 'HOLIDAY 法定节假日 / WORKDAY 调休上班日',
    label           varchar(100)             DEFAULT NULL COMMENT '节假日或调休名称',
    source          varchar(16)     NOT NULL DEFAULT 'ADMIN' COMMENT 'BUILTIN 内置 / ADMIN 后台维护',
    create_by       varchar(64)              DEFAULT '' COMMENT '创建者',
    create_time     datetime                 DEFAULT NULL COMMENT '创建时间',
    update_by       varchar(64)              DEFAULT '' COMMENT '更新者',
    update_time     datetime                 DEFAULT NULL COMMENT '更新时间',
    PRIMARY KEY (work_date),
    KEY idx_notification_workday_type (day_type, work_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='法定工作日历例外';

-- 仅空表首次迁移写入 2026、2027 国务院办公厅公开安排；后台删除/修改后重跑脚本不会覆盖。
SET @workday_seed_count = (SELECT COUNT(*) FROM notification_workday_exception);
INSERT INTO notification_workday_exception
    (work_date, day_type, label, source, create_by, create_time, update_by, update_time)
SELECT seed.work_date, seed.day_type, seed.label, 'BUILTIN', 'builtin', NOW(), 'builtin', NOW()
FROM (
    -- 2026：国办发明电〔2025〕7号。仅记录落在周一至周五的放假日及周末调休上班日，其余周末默认休息。
    SELECT '2026-01-01' AS work_date, 'HOLIDAY' AS day_type, '元旦' AS label
    UNION ALL SELECT '2026-01-02','HOLIDAY','元旦'
    UNION ALL SELECT '2026-01-04','WORKDAY','元旦调休上班'
    UNION ALL SELECT '2026-02-14','WORKDAY','春节调休上班'
    UNION ALL SELECT '2026-02-16','HOLIDAY','春节'
    UNION ALL SELECT '2026-02-17','HOLIDAY','春节'
    UNION ALL SELECT '2026-02-18','HOLIDAY','春节'
    UNION ALL SELECT '2026-02-19','HOLIDAY','春节'
    UNION ALL SELECT '2026-02-20','HOLIDAY','春节'
    UNION ALL SELECT '2026-02-23','HOLIDAY','春节'
    UNION ALL SELECT '2026-02-28','WORKDAY','春节调休上班'
    UNION ALL SELECT '2026-04-06','HOLIDAY','清明节'
    UNION ALL SELECT '2026-05-01','HOLIDAY','劳动节'
    UNION ALL SELECT '2026-05-04','HOLIDAY','劳动节'
    UNION ALL SELECT '2026-05-05','HOLIDAY','劳动节'
    UNION ALL SELECT '2026-05-09','WORKDAY','劳动节调休上班'
    UNION ALL SELECT '2026-06-19','HOLIDAY','端午节'
    UNION ALL SELECT '2026-09-20','WORKDAY','国庆节调休上班'
    UNION ALL SELECT '2026-09-25','HOLIDAY','中秋节'
    UNION ALL SELECT '2026-10-01','HOLIDAY','国庆节'
    UNION ALL SELECT '2026-10-02','HOLIDAY','国庆节'
    UNION ALL SELECT '2026-10-05','HOLIDAY','国庆节'
    UNION ALL SELECT '2026-10-06','HOLIDAY','国庆节'
    UNION ALL SELECT '2026-10-07','HOLIDAY','国庆节'
    UNION ALL SELECT '2026-10-10','WORKDAY','国庆节调休上班'
    -- 2027：国办发明电〔2026〕10号。
    UNION ALL SELECT '2027-01-01','HOLIDAY','元旦'
    UNION ALL SELECT '2027-01-31','WORKDAY','春节调休上班'
    UNION ALL SELECT '2027-02-05','HOLIDAY','春节'
    UNION ALL SELECT '2027-02-08','HOLIDAY','春节'
    UNION ALL SELECT '2027-02-09','HOLIDAY','春节'
    UNION ALL SELECT '2027-02-10','HOLIDAY','春节'
    UNION ALL SELECT '2027-02-11','HOLIDAY','春节'
    UNION ALL SELECT '2027-02-12','HOLIDAY','春节'
    UNION ALL SELECT '2027-02-14','WORKDAY','春节调休上班'
    UNION ALL SELECT '2027-04-05','HOLIDAY','清明节'
    UNION ALL SELECT '2027-05-03','HOLIDAY','劳动节'
    UNION ALL SELECT '2027-05-04','HOLIDAY','劳动节'
    UNION ALL SELECT '2027-05-05','HOLIDAY','劳动节'
    UNION ALL SELECT '2027-05-08','WORKDAY','劳动节调休上班'
    UNION ALL SELECT '2027-06-09','HOLIDAY','端午节'
    UNION ALL SELECT '2027-09-15','HOLIDAY','中秋节'
    UNION ALL SELECT '2027-09-26','WORKDAY','国庆节调休上班'
    UNION ALL SELECT '2027-10-01','HOLIDAY','国庆节'
    UNION ALL SELECT '2027-10-04','HOLIDAY','国庆节'
    UNION ALL SELECT '2027-10-05','HOLIDAY','国庆节'
    UNION ALL SELECT '2027-10-06','HOLIDAY','国庆节'
    UNION ALL SELECT '2027-10-07','HOLIDAY','国庆节'
    UNION ALL SELECT '2027-10-09','WORKDAY','国庆节调休上班'
) seed
WHERE @workday_seed_count = 0;

-- ----------------------------
-- 菜单及按钮权限
-- ----------------------------
SET @notification_menu_id = (
    SELECT menu_id FROM sys_menu WHERE parent_id = 0 AND path = 'notification' AND menu_type = 'M' ORDER BY menu_id LIMIT 1
);

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, route_name, is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time, remark)
SELECT '工作日历', @notification_menu_id, 5, 'workday', 'notification/workday/index', 'NotificationWorkday', 1, 1, 'C', '0', '0',
       'notification:workday:list', 'date', 'admin', SYSDATE(), '中国大陆法定工作日历例外维护'
FROM DUAL
WHERE @notification_menu_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM sys_menu WHERE parent_id = @notification_menu_id AND path = 'workday' AND menu_type = 'C'
);

SET @notification_workday_menu_id = (
    SELECT menu_id FROM sys_menu WHERE parent_id = @notification_menu_id AND path = 'workday' AND menu_type = 'C' ORDER BY menu_id LIMIT 1
);

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, route_name, is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time, remark)
SELECT '日历维护', @notification_workday_menu_id, 1, '', NULL, '', 1, 0, 'F', '0', '0', 'notification:workday:edit', '#', 'admin', SYSDATE(), ''
FROM DUAL
WHERE @notification_workday_menu_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM sys_menu WHERE parent_id = @notification_workday_menu_id AND perms = 'notification:workday:edit'
);

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN sys_menu m ON m.menu_id = @notification_workday_menu_id OR m.parent_id = @notification_workday_menu_id
WHERE r.role_key = 'admin' AND r.status = '0' AND r.del_flag = '0'
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.role_id AND rm.menu_id = m.menu_id);

COMMIT;
