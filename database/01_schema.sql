-- ============================================================================
-- Astra 数据库初始化脚本（MySQL 8.0.16+ / InnoDB / utf8mb4）
-- 步骤 4：数据库设计 DDL
-- 依据：docs/domain-model.md v0.1、docs/requirements.md v0.1
-- 使用方式（开发/测试环境）：mysql -u root -p < database/01_schema.sql
-- 注意：本脚本会 DROP 同名表后重建，仅用于开发/测试初始化，禁止直接用于生产。
-- 表归属：
--   astra-core      : iam_* / chat_* / audit_*
--   astra-workbench : wb_*
--   astra-agent     : agent_*
-- ============================================================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

CREATE DATABASE IF NOT EXISTS `astra`
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;
USE `astra`;

-- ---------------------------------------------------------------------------
-- 清理旧表（按依赖逆序）
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS `agent_tool_approval`;
DROP TABLE IF EXISTS `agent_tool_call`;
DROP TABLE IF EXISTS `agent_trace_event`;
DROP TABLE IF EXISTS `agent_run`;
DROP TABLE IF EXISTS `agent_message`;
DROP TABLE IF EXISTS `agent_session`;
DROP TABLE IF EXISTS `agent_model_config`;
DROP TABLE IF EXISTS `agent_skill`;
DROP TABLE IF EXISTS `wb_personal_todo`;
DROP TABLE IF EXISTS `wb_task_source_message`;
DROP TABLE IF EXISTS `wb_task`;
DROP TABLE IF EXISTS `wb_question_reply`;
DROP TABLE IF EXISTS `wb_question_source_message`;
DROP TABLE IF EXISTS `wb_question_thread`;
DROP TABLE IF EXISTS `wb_event_evidence`;
DROP TABLE IF EXISTS `wb_event`;
DROP TABLE IF EXISTS `audit_log`;
DROP TABLE IF EXISTS `chat_message_dedupe`;
DROP TABLE IF EXISTS `chat_message_mention`;
DROP TABLE IF EXISTS `chat_message`;
DROP TABLE IF EXISTS `chat_conversation_member`;
DROP TABLE IF EXISTS `chat_conversation`;
DROP TABLE IF EXISTS `iam_user`;
DROP TABLE IF EXISTS `iam_department`;

-- ============================================================================
-- 模块：astra-core（iam_* / chat_* / audit_*）
-- ============================================================================

CREATE TABLE `iam_department` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name` VARCHAR(64) NOT NULL COMMENT '部门名称',
  `sort_order` INT NOT NULL DEFAULT 0 COMMENT '通讯录展示顺序',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_iam_department_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='部门字典（astra-core）';

CREATE TABLE `iam_user` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `account` VARCHAR(32) NOT NULL COMMENT '登录账号（业务编号，唯一）',
  `password_hash` VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希',
  `name` VARCHAR(50) NOT NULL COMMENT '姓名',
  `department_id` BIGINT UNSIGNED NOT NULL COMMENT '所属部门',
  `position` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '岗位',
  `role` ENUM('FRONTLINE','OPS','MANAGER','ADMIN') NOT NULL DEFAULT 'FRONTLINE' COMMENT '角色：一线员工/运维人员/业务管理人员/系统管理员',
  `status` ENUM('ACTIVE','DISABLED') NOT NULL DEFAULT 'ACTIVE' COMMENT '账号状态',
  `leader_id` BIGINT UNSIGNED NULL COMMENT '直属主管用户 id',
  `is_builtin` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否内置账号（内置管理员不可停用/删除）',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_iam_user_account` (`account`),
  KEY `idx_iam_user_department` (`department_id`),
  KEY `idx_iam_user_leader` (`leader_id`),
  KEY `idx_iam_user_role_status` (`role`, `status`),
  KEY `idx_iam_user_name` (`name`),
  CONSTRAINT `fk_iam_user_department` FOREIGN KEY (`department_id`) REFERENCES `iam_department` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_iam_user_leader` FOREIGN KEY (`leader_id`) REFERENCES `iam_user` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户/账号（astra-core）';

CREATE TABLE `chat_conversation` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `code` VARCHAR(32) NOT NULL COMMENT '会话业务编号（C001/DM-...）',
  `conversation_type` ENUM('DIRECT','GROUP') NOT NULL COMMENT '单聊/群聊',
  `name` VARCHAR(100) NOT NULL DEFAULT '' COMMENT '群聊名称；单聊可空',
  `direct_key` VARCHAR(80) NULL COMMENT '单聊唯一键：min(userId):max(userId)，群聊为 NULL',
  `created_by` BIGINT UNSIGNED NULL COMMENT '创建人（种子数据可空）',
  `last_message_at` DATETIME(3) NULL COMMENT '最后一条消息时间（会话列表排序用）',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chat_conversation_code` (`code`),
  UNIQUE KEY `uk_chat_conversation_direct_key` (`direct_key`),
  KEY `idx_chat_conversation_last_msg` (`last_message_at`),
  KEY `idx_chat_conversation_created_by` (`created_by`),
  CONSTRAINT `fk_chat_conversation_created_by` FOREIGN KEY (`created_by`) REFERENCES `iam_user` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='会话（astra-core）';

CREATE TABLE `chat_conversation_member` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `conversation_id` BIGINT UNSIGNED NOT NULL COMMENT '会话 id',
  `user_id` BIGINT UNSIGNED NOT NULL COMMENT '成员用户 id',
  `joined_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '加入时间',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chat_member_conversation_user` (`conversation_id`, `user_id`),
  KEY `idx_chat_member_user` (`user_id`),
  CONSTRAINT `fk_chat_member_conversation` FOREIGN KEY (`conversation_id`) REFERENCES `chat_conversation` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_chat_member_user` FOREIGN KEY (`user_id`) REFERENCES `iam_user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='会话成员（astra-core）';

CREATE TABLE `chat_message` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `code` VARCHAR(32) NOT NULL COMMENT '消息业务编号（MA000001 等，用于引用/展示）',
  `conversation_id` BIGINT UNSIGNED NOT NULL COMMENT '所属会话',
  `sender_id` BIGINT UNSIGNED NOT NULL COMMENT '发送人',
  `content` TEXT NOT NULL COMMENT '文本正文',
  `sent_at` DATETIME(3) NOT NULL COMMENT '发送时间',
  `reply_to_message_id` BIGINT UNSIGNED NULL COMMENT '引用的消息 id',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chat_message_code` (`code`),
  KEY `idx_chat_message_conversation_time` (`conversation_id`, `sent_at`, `id`),
  KEY `idx_chat_message_sender_time` (`sender_id`, `sent_at`),
  KEY `idx_chat_message_reply_to` (`reply_to_message_id`),
  CONSTRAINT `fk_chat_message_conversation` FOREIGN KEY (`conversation_id`) REFERENCES `chat_conversation` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_chat_message_sender` FOREIGN KEY (`sender_id`) REFERENCES `iam_user` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_chat_message_reply_to` FOREIGN KEY (`reply_to_message_id`) REFERENCES `chat_message` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='消息（astra-core）';

CREATE TABLE `chat_message_mention` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `message_id` BIGINT UNSIGNED NOT NULL COMMENT '消息 id',
  `mentioned_user_id` BIGINT UNSIGNED NOT NULL COMMENT '被 @ 用户 id',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chat_mention_message_user` (`message_id`, `mentioned_user_id`),
  KEY `idx_chat_mention_user_message` (`mentioned_user_id`, `message_id`),
  CONSTRAINT `fk_chat_mention_message` FOREIGN KEY (`message_id`) REFERENCES `chat_message` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_chat_mention_user` FOREIGN KEY (`mentioned_user_id`) REFERENCES `iam_user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='消息 @ 提及（astra-core）';

CREATE TABLE `chat_message_dedupe` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `sender_id` BIGINT UNSIGNED NOT NULL COMMENT '发送人',
  `conversation_id` BIGINT UNSIGNED NOT NULL COMMENT '目标会话',
  `reply_to_message_id` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '引用消息 id；无引用为 0（哨兵值，不建外键）',
  `content_hash` CHAR(64) NOT NULL COMMENT '正文 SHA-256 十六进制哈希',
  `intent_hash` CHAR(64) NULL COMMENT '完整请求指纹，含调用场景、引用、提及、证据等',
  `client_key_hash` CHAR(64) NULL COMMENT '客户端幂等键摘要',
  `dedupe_bucket` BIGINT NOT NULL COMMENT '幂等时间窗桶（由应用计算，如 epoch/60）',
  `message_id` BIGINT UNSIGNED NOT NULL COMMENT '命中的已有消息 id',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chat_dedupe_key` (`sender_id`, `conversation_id`, `reply_to_message_id`, `content_hash`, `dedupe_bucket`),
  UNIQUE KEY `uk_chat_dedupe_client` (`sender_id`, `conversation_id`, `client_key_hash`),
  KEY `idx_chat_dedupe_message` (`message_id`),
  CONSTRAINT `fk_chat_dedupe_sender` FOREIGN KEY (`sender_id`) REFERENCES `iam_user` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_chat_dedupe_conversation` FOREIGN KEY (`conversation_id`) REFERENCES `chat_conversation` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_chat_dedupe_message` FOREIGN KEY (`message_id`) REFERENCES `chat_message` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='消息发送幂等记录（BR-13；可定期清理过期记录）';

CREATE TABLE `audit_log` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `occurred_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '发生时间',
  `actor_id` BIGINT UNSIGNED NULL COMMENT '操作人用户 id；系统操作为 NULL',
  `action_type` VARCHAR(64) NOT NULL COMMENT '动作类型，如 AUTH_LOGIN_FAILED / MESSAGE_SENT / AGENT_TOOL_APPROVED',
  `target_type` VARCHAR(32) NULL COMMENT '目标类型，如 USER / CONVERSATION / MESSAGE / QUESTION / TASK / SKILL / MODEL_CONFIG',
  `target_id` BIGINT UNSIGNED NULL COMMENT '目标内部数字主键 id（多态引用，不建外键）',
  `target_code` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '目标业务编号/名称（如 U011/Q-101/MA000001/TASK-001/SK-1/default）',
  `summary` VARCHAR(500) NOT NULL DEFAULT '' COMMENT '脱敏摘要（不含完整消息正文/密钥/Prompt）',
  `result` ENUM('SUCCESS','FAILED','DENIED') NOT NULL DEFAULT 'SUCCESS' COMMENT '结果',
  `request_id` VARCHAR(64) NULL COMMENT '请求追踪 id / traceId / runId',
  `detail` JSON NULL COMMENT '可选脱敏详情 JSON',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_audit_time` (`occurred_at`),
  KEY `idx_audit_actor_time` (`actor_id`, `occurred_at`),
  KEY `idx_audit_action_time` (`action_type`, `occurred_at`),
  KEY `idx_audit_request` (`request_id`),
  KEY `idx_audit_target` (`target_type`, `target_id`),
  KEY `idx_audit_target_code` (`target_type`, `target_code`),
  CONSTRAINT `fk_audit_actor` FOREIGN KEY (`actor_id`) REFERENCES `iam_user` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='审计日志（astra-core；只追加，不提供修改/删除）';

-- ============================================================================
-- 模块：astra-workbench（wb_*）
-- ============================================================================

CREATE TABLE `wb_event` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `code` VARCHAR(32) NOT NULL COMMENT '事件业务编号（YS-1102 / RW-1130 等）',
  `title` VARCHAR(200) NOT NULL COMMENT '事件标题',
  `state` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '展示状态（可空；进展摘要/下一步/责任人由读模型按可见证据推导）',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wb_event_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='事件（astra-workbench）';

CREATE TABLE `wb_event_evidence` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `event_id` BIGINT UNSIGNED NOT NULL COMMENT '事件 id',
  `message_id` BIGINT UNSIGNED NOT NULL COMMENT '来源消息 id',
  `summary` VARCHAR(500) NOT NULL DEFAULT '' COMMENT '证据摘要（可空则取消息正文）',
  `stage` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '进展阶段标签',
  `kind` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '证据类型标签',
  `use_type` ENUM('NORMAL','CONTEXT_ONLY') NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL=可作进展/引用；CONTEXT_ONLY=只读背景',
  `sort_order` INT NOT NULL DEFAULT 0 COMMENT '展示顺序',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wb_event_evidence_event_message` (`event_id`, `message_id`),
  KEY `idx_wb_event_evidence_message` (`message_id`),
  CONSTRAINT `fk_wb_event_evidence_event` FOREIGN KEY (`event_id`) REFERENCES `wb_event` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_wb_event_evidence_message` FOREIGN KEY (`message_id`) REFERENCES `chat_message` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='事件证据（astra-workbench）';

CREATE TABLE `wb_question_thread` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `code` VARCHAR(32) NOT NULL COMMENT '问题单编号（Q-101 / ASK-...）',
  `event_id` BIGINT UNSIGNED NULL COMMENT '所属事件；独立问题为 NULL',
  `title` VARCHAR(200) NOT NULL COMMENT '问题标题',
  `question_text` TEXT NOT NULL COMMENT '问题正文',
  `asked_by` BIGINT UNSIGNED NOT NULL COMMENT '提问人',
  `asked_at` DATETIME(3) NOT NULL COMMENT '提问时间',
  `source_conversation_id` BIGINT UNSIGNED NULL COMMENT '来源会话',
  `anchor_message_id` BIGINT UNSIGNED NULL COMMENT '来源锚点消息',
  `assignee_id` BIGINT UNSIGNED NULL COMMENT '处理人；空=待认领',
  `status` ENUM('UNCLAIMED','OPEN','REPLIED','CONFIRMED','RESOLVED','REOPENED','PARTIAL') NOT NULL DEFAULT 'UNCLAIMED' COMMENT '问题状态（P0 强制流转：UNCLAIMED/OPEN→REPLIED）',
  `kind` VARCHAR(32) NOT NULL DEFAULT '咨询' COMMENT '类型（故障/资源/咨询等）',
  `topic` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '主题归类',
  `department_id` BIGINT UNSIGNED NULL COMMENT '部门快照（用于统计/筛选）',
  `resolved_at` DATETIME(3) NULL COMMENT '解决时间（样例/P1）',
  `verify_summary` VARCHAR(500) NOT NULL DEFAULT '' COMMENT '验证结果摘要（样例/P1）',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wb_question_code` (`code`),
  KEY `idx_wb_question_event` (`event_id`),
  KEY `idx_wb_question_status` (`status`),
  KEY `idx_wb_question_assignee` (`assignee_id`),
  KEY `idx_wb_question_asker` (`asked_by`),
  KEY `idx_wb_question_source_conv` (`source_conversation_id`),
  KEY `idx_wb_question_anchor` (`anchor_message_id`),
  KEY `idx_wb_question_department_time` (`department_id`, `asked_at`),
  KEY `idx_wb_question_kind_topic` (`kind`, `topic`),
  CONSTRAINT `fk_wb_question_event` FOREIGN KEY (`event_id`) REFERENCES `wb_event` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_wb_question_asked_by` FOREIGN KEY (`asked_by`) REFERENCES `iam_user` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_wb_question_source_conv` FOREIGN KEY (`source_conversation_id`) REFERENCES `chat_conversation` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_wb_question_anchor_msg` FOREIGN KEY (`anchor_message_id`) REFERENCES `chat_message` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_wb_question_assignee` FOREIGN KEY (`assignee_id`) REFERENCES `iam_user` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_wb_question_department` FOREIGN KEY (`department_id`) REFERENCES `iam_department` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='问题单（astra-workbench）';

CREATE TABLE `wb_question_source_message` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `question_id` BIGINT UNSIGNED NOT NULL COMMENT '问题单 id',
  `message_id` BIGINT UNSIGNED NOT NULL COMMENT '来源消息 id',
  `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wb_question_source_question_msg` (`question_id`, `message_id`),
  KEY `idx_wb_question_source_message` (`message_id`),
  CONSTRAINT `fk_wb_question_source_question` FOREIGN KEY (`question_id`) REFERENCES `wb_question_thread` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_wb_question_source_message` FOREIGN KEY (`message_id`) REFERENCES `chat_message` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='问题单来源消息关联（astra-workbench）';

CREATE TABLE `wb_question_reply` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `question_id` BIGINT UNSIGNED NOT NULL COMMENT '问题单 id',
  `message_id` BIGINT UNSIGNED NOT NULL COMMENT '答复消息 id（一条消息至多绑定一个问题）',
  `replied_by` BIGINT UNSIGNED NOT NULL COMMENT '答复人',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wb_question_reply_message` (`message_id`),
  KEY `idx_wb_question_reply_question_time` (`question_id`, `created_at`),
  CONSTRAINT `fk_wb_question_reply_question` FOREIGN KEY (`question_id`) REFERENCES `wb_question_thread` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_wb_question_reply_message` FOREIGN KEY (`message_id`) REFERENCES `chat_message` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_wb_question_reply_user` FOREIGN KEY (`replied_by`) REFERENCES `iam_user` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='问题答复（astra-workbench；答复即置问题为 REPLIED）';

CREATE TABLE `wb_task` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `code` VARCHAR(32) NOT NULL COMMENT '任务编号（TASK-001 等）',
  `event_id` BIGINT UNSIGNED NOT NULL COMMENT '所属事件',
  `task_text` VARCHAR(500) NOT NULL COMMENT '任务说明',
  `owner_id` BIGINT UNSIGNED NULL COMMENT '负责人；空=待认领',
  `status` ENUM('UNCONFIRMED','ASSIGNED','COMPLETED') NOT NULL DEFAULT 'UNCONFIRMED' COMMENT '任务状态',
  `due_text` VARCHAR(100) NOT NULL DEFAULT '' COMMENT '期限文本（如“12月2日中午前”）',
  `created_by` BIGINT UNSIGNED NULL COMMENT '创建人',
  `completed_at` DATETIME(3) NULL COMMENT '完成时间（样例/P1）',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wb_task_code` (`code`),
  KEY `idx_wb_task_event` (`event_id`),
  KEY `idx_wb_task_owner_status` (`owner_id`, `status`),
  CONSTRAINT `fk_wb_task_event` FOREIGN KEY (`event_id`) REFERENCES `wb_event` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_wb_task_owner` FOREIGN KEY (`owner_id`) REFERENCES `iam_user` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_wb_task_created_by` FOREIGN KEY (`created_by`) REFERENCES `iam_user` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='任务（astra-workbench）';

CREATE TABLE `wb_task_source_message` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `task_id` BIGINT UNSIGNED NOT NULL COMMENT '任务 id',
  `message_id` BIGINT UNSIGNED NOT NULL COMMENT '来源消息 id',
  `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wb_task_source_task_msg` (`task_id`, `message_id`),
  KEY `idx_wb_task_source_message` (`message_id`),
  CONSTRAINT `fk_wb_task_source_task` FOREIGN KEY (`task_id`) REFERENCES `wb_task` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_wb_task_source_message` FOREIGN KEY (`message_id`) REFERENCES `chat_message` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='任务来源消息关联（astra-workbench）';

CREATE TABLE `wb_personal_todo` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` BIGINT UNSIGNED NOT NULL COMMENT '所属用户（仅本人可见）',
  `task_id` BIGINT UNSIGNED NOT NULL COMMENT '关联任务',
  `todo_text` VARCHAR(80) NOT NULL COMMENT '待办事项（接口/UI 限制 ≤80 字，与 OpenAPI maxLength=80 一致）',
  `due_date` DATE NULL COMMENT '期限日期 YYYY-MM-DD，可空',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wb_personal_todo_user_task` (`user_id`, `task_id`),
  KEY `idx_wb_personal_todo_task` (`task_id`),
  CONSTRAINT `fk_wb_personal_todo_user` FOREIGN KEY (`user_id`) REFERENCES `iam_user` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_wb_personal_todo_task` FOREIGN KEY (`task_id`) REFERENCES `wb_task` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='个人待办（astra-workbench）';

-- ============================================================================
-- 模块：astra-agent（agent_*）
-- ============================================================================

CREATE TABLE `agent_skill` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name` VARCHAR(80) NOT NULL COMMENT 'Skill 名称',
  `description` VARCHAR(500) NOT NULL DEFAULT '' COMMENT '说明',
  `prompt_template` TEXT NOT NULL COMMENT '提示词模板（可含变量占位，如 {event}）',
  `allowed_tools` JSON NOT NULL COMMENT '允许使用的 Tool 名称数组（P0 5 个 Tool 的子集）',
  `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用',
  `created_by` BIGINT UNSIGNED NULL COMMENT '创建人（管理员）',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_agent_skill_name` (`name`),
  KEY `idx_agent_skill_enabled` (`enabled`),
  KEY `idx_agent_skill_created_by` (`created_by`),
  CONSTRAINT `fk_agent_skill_created_by` FOREIGN KEY (`created_by`) REFERENCES `iam_user` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Agent 技能/预设（astra-agent；P0 仅管理员维护）';

CREATE TABLE `agent_model_config` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `config_key` VARCHAR(32) NOT NULL DEFAULT 'default' COMMENT '配置键（P0 单例 default）',
  `base_url` VARCHAR(255) NOT NULL COMMENT 'OpenAI 兼容接口 base_url',
  `model` VARCHAR(100) NOT NULL COMMENT '模型名称',
  `api_key_encrypted` TEXT NOT NULL COMMENT 'API Key 密文（服务端加密保存，接口不回传明文）',
  `temperature` DECIMAL(3,2) NOT NULL DEFAULT 0.30 COMMENT '采样温度 0~2',
  `max_tokens` INT UNSIGNED NOT NULL DEFAULT 2048 COMMENT '最大输出 tokens 1~32768',
  `timeout_seconds` INT UNSIGNED NOT NULL DEFAULT 55 COMMENT '请求超时秒 1~600',
  `updated_by` BIGINT UNSIGNED NULL COMMENT '最后修改人',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_agent_model_config_key` (`config_key`),
  CONSTRAINT `fk_agent_model_config_updated_by` FOREIGN KEY (`updated_by`) REFERENCES `iam_user` (`id`) ON DELETE SET NULL,
  CONSTRAINT `chk_agent_model_temperature` CHECK (`temperature` >= 0 AND `temperature` <= 2),
  CONSTRAINT `chk_agent_model_max_tokens` CHECK (`max_tokens` BETWEEN 1 AND 32768),
  CONSTRAINT `chk_agent_model_timeout` CHECK (`timeout_seconds` BETWEEN 1 AND 600)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Agent 模型配置（astra-agent；无旧检索参数、无全局 Prompt）';

CREATE TABLE `agent_session` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` BIGINT UNSIGNED NOT NULL COMMENT '所属用户',
  `title` VARCHAR(200) NOT NULL DEFAULT '' COMMENT '会话标题',
  `context_refs` JSON NULL COMMENT '最近上下文引用快照（AgentContextRef 数组）',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_agent_session_user_time` (`user_id`, `updated_at`),
  CONSTRAINT `fk_agent_session_user` FOREIGN KEY (`user_id`) REFERENCES `iam_user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Agent 会话（astra-agent；仅本人可访问）';

CREATE TABLE `agent_message` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `session_id` BIGINT UNSIGNED NOT NULL COMMENT '所属会话',
  `message_role` ENUM('USER','ASSISTANT') NOT NULL COMMENT '消息角色',
  `message_content` MEDIUMTEXT NOT NULL COMMENT '消息文本',
  `context_refs` JSON NULL COMMENT '用户消息附带的 @this 结构化上下文引用（可空）',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_agent_message_session_time` (`session_id`, `created_at`, `id`),
  CONSTRAINT `fk_agent_message_session` FOREIGN KEY (`session_id`) REFERENCES `agent_session` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Agent 会话消息（astra-agent）';

CREATE TABLE `agent_run` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `session_id` BIGINT UNSIGNED NOT NULL COMMENT '所属会话',
  `user_id` BIGINT UNSIGNED NOT NULL COMMENT '发起用户',
  `skill_id` BIGINT UNSIGNED NULL COMMENT '使用的 Skill（可空）',
  `run_status` ENUM('RUNNING','WAITING_APPROVAL','SUCCEEDED','FAILED','CANCELLED','TIMEOUT') NOT NULL DEFAULT 'RUNNING' COMMENT '运行状态',
  `input_message_id` BIGINT UNSIGNED NOT NULL COMMENT '触发本次运行的用户消息',
  `output_message_id` BIGINT UNSIGNED NULL COMMENT '最终助手消息（完成时写回）',
  `context_refs` JSON NULL COMMENT '本次运行解析后的上下文引用快照',
  `step_count` INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '已执行步骤/循环计数',
  `error_code` VARCHAR(64) NULL COMMENT '错误码',
  `error_message` VARCHAR(500) NULL COMMENT '错误信息',
  `started_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `ended_at` DATETIME(3) NULL COMMENT '结束时间',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_agent_run_session` (`session_id`, `started_at`),
  KEY `idx_agent_run_user_time` (`user_id`, `started_at`),
  KEY `idx_agent_run_status` (`run_status`),
  KEY `idx_agent_run_skill` (`skill_id`),
  KEY `idx_agent_run_input_message` (`input_message_id`),
  KEY `idx_agent_run_output_message` (`output_message_id`),
  CONSTRAINT `fk_agent_run_session` FOREIGN KEY (`session_id`) REFERENCES `agent_session` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_agent_run_user` FOREIGN KEY (`user_id`) REFERENCES `iam_user` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_agent_run_skill` FOREIGN KEY (`skill_id`) REFERENCES `agent_skill` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_agent_run_input_message` FOREIGN KEY (`input_message_id`) REFERENCES `agent_message` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_agent_run_output_message` FOREIGN KEY (`output_message_id`) REFERENCES `agent_message` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Agent 运行记录（astra-agent）';

CREATE TABLE `agent_trace_event` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `run_id` BIGINT UNSIGNED NOT NULL COMMENT '所属运行',
  `seq` INT UNSIGNED NOT NULL COMMENT '运行内顺序号（从 1 递增）',
  `trace_type` VARCHAR(40) NOT NULL COMMENT '事件类型：run_started/status/text_delta/text/tool_call/tool_result/approval_required/approval_decided/error/run_finished 等',
  `payload` JSON NOT NULL COMMENT '脱敏事件负载（不存模型私有推理原文）',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_agent_trace_run_seq` (`run_id`, `seq`),
  KEY `idx_agent_trace_run_time` (`run_id`, `created_at`),
  CONSTRAINT `fk_agent_trace_run` FOREIGN KEY (`run_id`) REFERENCES `agent_run` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Agent 执行过程事件（astra-agent；SSE 落库与回看）';

CREATE TABLE `agent_tool_call` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `run_id` BIGINT UNSIGNED NOT NULL COMMENT '所属运行',
  `tool_name` VARCHAR(64) NOT NULL COMMENT 'Tool 名称',
  `arguments` JSON NOT NULL COMMENT '已通过 schema 校验的参数',
  `call_status` ENUM('PROPOSED','PENDING_APPROVAL','APPROVED','REJECTED','EXECUTING','SUCCEEDED','FAILED','CANCELLED') NOT NULL DEFAULT 'PROPOSED' COMMENT 'Tool 调用状态',
  `read_only` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否只读 Tool',
  `result_summary` VARCHAR(1000) NOT NULL DEFAULT '' COMMENT '结果摘要',
  `result_data` JSON NULL COMMENT '脱敏/引用摘要结果（可空）',
  `error_message` VARCHAR(500) NULL COMMENT '错误信息',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `started_at` DATETIME(3) NULL,
  `ended_at` DATETIME(3) NULL,
  PRIMARY KEY (`id`),
  KEY `idx_agent_tool_call_run` (`run_id`, `created_at`),
  KEY `idx_agent_tool_call_status` (`call_status`),
  KEY `idx_agent_tool_call_name` (`tool_name`),
  CONSTRAINT `fk_agent_tool_call_run` FOREIGN KEY (`run_id`) REFERENCES `agent_run` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Agent Tool 调用记录（astra-agent）';

CREATE TABLE `agent_tool_approval` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tool_call_id` BIGINT UNSIGNED NOT NULL COMMENT 'Tool 调用 id（一次调用一条审批）',
  `user_id` BIGINT UNSIGNED NOT NULL COMMENT '有权审批的用户（Run 所属用户）',
  `decision` ENUM('APPROVED','REJECTED') NULL COMMENT '审批决定；NULL=待审批',
  `approved_arguments` JSON NULL COMMENT '本人确认的完整规范化参数；历史审批不回填',
  `decided_at` DATETIME(3) NULL COMMENT '决定时间',
  `expires_at` DATETIME(3) NOT NULL COMMENT '审批过期时间（建议 TTL 10 分钟）',
  `note` VARCHAR(500) NOT NULL DEFAULT '' COMMENT '备注/取消原因',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_agent_tool_approval_call` (`tool_call_id`),
  KEY `idx_agent_tool_approval_user` (`user_id`, `decision`),
  CONSTRAINT `fk_agent_tool_approval_call` FOREIGN KEY (`tool_call_id`) REFERENCES `agent_tool_call` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_agent_tool_approval_user` FOREIGN KEY (`user_id`) REFERENCES `iam_user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Agent 写入 Tool 审批（astra-agent；写入前必须由用户本人确认）';

SET FOREIGN_KEY_CHECKS = 1;
