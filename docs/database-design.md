# Astra 数据库设计 · Iter 3

| 项目 | 内容 |
|---|---|
| 版本 | Iter 3（已确认的目标，交付进度见验收门禁） |
| 日期 | 2027-01-01 |
| 输入 | `docs/domain-model.md`、`docs/requirements.md`、`docs/ui-design.md` §2/§9 |
| 目标数据库 | MySQL 8.0.16+（InnoDB / utf8mb4 / utf8mb4_0900_ai_ci），开发库名 `astra` |
| 交付文件 | `database/01_schema.sql`（DDL）、`database/02_seed_sample.sql`（样例数据）、`database/README.md`（导入说明） |
| 状态 | Iter 3 审批参数由 Flyway V3 增量交付 |

> 说明：本文描述表结构设计、模块归属、索引/约束与样例数据口径；运行时以 Flyway 迁移为准，`database/01_schema.sql` 为对应结构快照。

---

## 1. 设计原则

1. **单库按模块分表**：MySQL 单库 `astra`，表前缀标识归属：`astra-core` → `iam_* / chat_* / audit_*`；`astra-workbench` → `wb_*`；`astra-agent` → `agent_*`。代码层仍禁止跨模块 Mapper/表直连；DDL 中的物理外键用于保证数据完整性（跨模块外键仅约束存在性/级联清理，不代表允许跨模块业务访问）。
2. **主键与业务编号分离**：内部统一 `id BIGINT UNSIGNED AUTO_INCREMENT`；对外展示/引用的业务编号单独存 `account / code` 等唯一键（如 `U011`、`C004`、`MA000001`、`YS-1102`、`Q-101`、`TASK-001`、`SK-1`）。
3. **时间统一 `DATETIME(3)`**，默认 `CURRENT_TIMESTAMP(3)`，`updated_at` 自动更新；业务时间均为服务端时间（无原型 `asOf` 时点回放字段）。
4. **只追加/不软删**：P0 不提供删除消息、会话、用户、审计日志等 API；用户停用用 `iam_user.status=DISABLED`；审计表只追加。
5. **明确不建表**：工单/Order 及工单草稿、跨部门查阅申请/时间窗授权、通知/提醒、消息撤回/已读回执、附件、多租户/组织、原型模拟状态（sim/branches/localStorage）、旧检索参数/Prompt 配置。P1 个人记忆/个人 Skill 等不预建表，在 P1 设计中增量迁移。
6. **安全**：`iam_user.password_hash` 存 BCrypt 哈希；`agent_model_config.api_key_encrypted` 存服务端加密密文，任何接口不回传明文；`audit_log.detail/summary` 禁止存完整业务消息正文/密钥/Prompt 原文。

---

## 2. 模块与表清单（共 24 张）

| 模块 | 表 | 说明 |
|---|---|---|
| core | `iam_department` | 部门字典（通讯录/用户归属/部门统计维度） |
| core | `iam_user` | 用户账号、密码哈希、角色、状态、直属主管、内置账号标记 |
| core | `chat_conversation` | 会话（单聊/群聊）；`direct_key` 保证单聊双方唯一；`last_message_at` 排序 |
| core | `chat_conversation_member` | 会话成员关系（读写权限唯一依据） |
| core | `chat_message` | 消息（文本、引用回复、发送时间、业务编号） |
| core | `chat_message_mention` | 消息 @ 提及关系（支持「@我」筛选/角标） |
| core | `chat_message_dedupe` | 发送幂等记录（BR-13；唯一键命中返回已有消息） |
| core | `audit_log` | 审计日志（只追加、脱敏、可筛选分页） |
| workbench | `wb_event` | 事件主数据（业务编号、标题、状态） |
| workbench | `wb_event_evidence` | 事件证据：事件 ↔ 消息，含摘要/阶段/类型/是否只读背景 |
| workbench | `wb_question_thread` | 问题单（挂事件或独立；7 种状态保留，P0 强制流转子集） |
| workbench | `wb_question_source_message` | 问题单来源/关联消息 |
| workbench | `wb_question_reply` | 问题答复（消息 ↔ 问题，一条消息最多答复一个问题；写入即置 REPLIED） |
| workbench | `wb_task` | 任务（所属事件、负责人、状态、期限文本） |
| workbench | `wb_task_source_message` | 任务来源消息 |
| workbench | `wb_personal_todo` | 个人待办（仅本人、每人每任务唯一、不改任务） |
| agent | `agent_skill` | Skill 预设（名称/说明/提示词模板/工具白名单 JSON/启停） |
| agent | `agent_model_config` | OpenAI 兼容模型配置（单例 `config_key='default'`；无检索参数/Prompt 页字段） |
| agent | `agent_session` | Agent 会话（仅本人；标题、上下文引用快照） |
| agent | `agent_message` | Agent 会话消息（USER/ASSISTANT；用户消息可带 显式 结构化引用） |
| agent | `agent_run` | Agent 一次运行（状态机、输入/输出消息、步数、错误、起止时间） |
| agent | `agent_trace_event` | 执行过程事件（SSE 事件/时间线落库，按 `seq` 顺序回看） |
| agent | `agent_tool_call` | Tool 调用（参数 JSON、只读标记、状态、结果摘要/脱敏数据） |
| agent | `agent_tool_approval` | 写入 Tool 审批（一次调用一条；`decision NULL` 为待审批；TTL） |

### 2.1 关系概览

```
iam_department 1 ── * iam_user (self: leader_id)
iam_user 1 ── * chat_conversation_member * ── 1 chat_conversation
chat_conversation 1 ── * chat_message 1 ── * chat_message_mention
chat_message 1 ── 0..1 chat_message (reply_to_message_id)
chat_message 1 ── 0..1 chat_message_dedupe (message_id)

wb_event 1 ── * wb_event_evidence * ── 1 chat_message
wb_event 1 ── * wb_question_thread (event_id 可空)
wb_question_thread 1 ── * wb_question_source_message * ── 1 chat_message
wb_question_thread 1 ── * wb_question_reply 1 ── 1 chat_message (message_id 唯一)
wb_event 1 ── * wb_task 1 ── * wb_task_source_message * ── 1 chat_message
iam_user 1 ── * wb_personal_todo * ── 1 wb_task (user_id + task_id 唯一)

agent_skill 1 ── * agent_run (skill_id 可空)
iam_user 1 ── * agent_session 1 ── * agent_message
agent_session 1 ── * agent_run * ── 1 agent_message (input_message_id) / 0..1 agent_message (output_message_id)
agent_run 1 ── * agent_trace_event (run_id + seq 唯一)
agent_run 1 ── * agent_tool_call 1 ── 0..1 agent_tool_approval (tool_call_id 唯一)

audit_log.actor_id ──> iam_user.id（可空=系统/登录失败等）
```

---

## 3. 表结构设计说明

> 字段类型/默认值/索引完整定义见 `database/01_schema.sql`；以下说明关键字段、设计理由与业务规则落点。

### 3.1 `astra-core`

#### `iam_department`
- `id`、`name`（唯一）、`sort_order`、`created_at/updated_at`。
- 部门为只读字典（种子导入）；P0 不提供部门管理页面。样例含 5 个业务部门 + `平台运维`（管理员归属）。

#### `iam_user`
- 关键列：`account`（唯一登录名）、`password_hash`（BCrypt）、`name`、`department_id`、`position`、`role`（`FRONTLINE/OPS/MANAGER/ADMIN`）、`status`（`ACTIVE/DISABLED`）、`leader_id`（自关联，可空）、`is_builtin`。
- 保护规则落点：内置管理员 `is_builtin=1` 不可停用/删除（应用层 + 可选数据库触发器/服务校验）；不能移除最后一个 `ADMIN`（应用层事务校验）；停用账号不能登录/发送（应用层每次请求按 `status` 校验）。
- 索引：`account` 唯一；`department_id`、`leader_id`、`(role,status)`、`name`（通讯录/管理列表搜索）。

#### `chat_conversation`
- 关键列：`code`（唯一，如 `C001`）、`conversation_type`（`DIRECT/GROUP`）、`name`、`direct_key`（仅单聊填 `min(userId):max(userId)`，唯一键保证双方单聊唯一）、`created_by`、`last_message_at`。
- 单聊唯一性：由应用写入 `direct_key`，数据库唯一键 `uk_chat_conversation_direct_key` 兜底（群聊 `NULL`，MySQL 唯一索引允许多个 NULL）。
- `last_message_at` 为列表排序的冗余字段，消息发送/种子导入后更新；无消息会话按 `created_at` 排序。
- 不存消息撤回/置顶/免打扰等 P0 外字段。

#### `chat_conversation_member`
- 关键列：`conversation_id`、`user_id`、`joined_at`；唯一键 `(conversation_id,user_id)`；索引 `user_id`。
- 权限唯一依据：业务用户读取/发送消息必须存在成员记录且账号 `ACTIVE`；P0 无退出/踢人/离群模拟字段。

#### `chat_message`
- 关键列：`code`（唯一业务编号，样例 `MA000001`）、`conversation_id`、`sender_id`、`content`（TEXT）、`sent_at`、`reply_to_message_id`（同会话引用，可空）。
- 索引：`(conversation_id, sent_at, id)` 支持会话消息游标/时间分页；`(sender_id, sent_at)`；`reply_to_message_id`。
- 不存 `read_at/status/recalled` 等已读/撤回模拟字段（Q-05 非目标）。
- 引用必须同会话：MySQL 无法用普通 CHECK 跨行校验，由领域服务在写入前校验；外键 `reply_to_message_id` 仅保证目标消息存在。

#### `chat_message_mention`
- 关键列：`message_id`、`mentioned_user_id`；唯一键 `(message_id, mentioned_user_id)`，索引 `(mentioned_user_id, message_id)`。
- 支撑「@我」会话筛选与导航角标（近 30 条可见消息内）；被 @ 用户必须为当前活跃会话成员（应用层校验）。

#### `chat_message_dedupe`（BR-13）
- 关键列：`sender_id`、`conversation_id`、`reply_to_message_id`（无引用用 `0` 哨兵值，避免 NULL 破坏唯一索引）、`content_hash`（正文 SHA-256）、`dedupe_bucket`（应用计算的时间窗桶，例如 `epoch秒 / 60`）、`message_id`（命中的已有消息）。
- V2 增加 intent_hash（完整请求指纹）、client_key_hash（可空）及发送人、会话、客户端键联合唯一约束。BR-13 与客户端键均需检查，完整指纹冲突返回 409，保留 24h。算法见 technical-design §3.4。
- 唯一键 `(sender_id, conversation_id, reply_to_message_id, content_hash, dedupe_bucket)`：同一发送人+会话+引用+正文在同一时间窗重复提交时插入冲突，服务读取已有 `message_id` 返回（幂等），不重复落库、不重复写问题答复/审计。
- 建议实现：服务端先查/Redis `SET NX` 快速去重；MySQL 唯一键作为最终一致性兜底；定期清理过期 bucket 记录。
- 只保存哈希，不保存第二次明文正文。

#### `audit_log`
- 关键列：`occurred_at`、`actor_id`（可空，系统/登录失败等）、`action_type`（如 `AUTH_LOGIN_FAILED`、`ACCOUNT_DISABLED`、`MESSAGE_SENT`、`WORKBENCH_REPLY_SENT`、`QUESTION_CREATED`、`TASK_CREATED`、`SKILL_UPDATED`、`MODEL_CONFIG_UPDATED`、`AGENT_TOOL_APPROVED/REJECTED` 等）、`target_type`（目标类型：`USER/CONVERSATION/MESSAGE/QUESTION/TASK/SKILL/MODEL_CONFIG` 等）、`target_id`（**内部数字主键 `BIGINT`**，可空；多态引用不建外键）、`target_code`（**业务编号/名称**字符串，如 `U011`、`Q-101`、`MA000001`、`TASK-001`、`SK-1`、`default`；无目标时为空串）、`summary`、`result`（`SUCCESS/FAILED/DENIED`）、`request_id`（请求/trace/run id）、`detail`（JSON，脱敏）。
  - 约定：`target_id` 永远存内部数字主键（如问题内部 id `21`），`target_code` 永远存业务编号/名称（如 `Q-101`）；禁止把 `Q-101` 等业务编号写入 `target_id`，也不要把数字主键当 `target_code`；若目标为系统级/无单一对象可两者留空（`target_id=NULL, target_code=''`）。
- 索引：`occurred_at`、`(actor_id,occurred_at)`、`(action_type,occurred_at)`、`request_id`、`(target_type,target_id)`、`(target_type,target_code)` 支持管理员筛选分页（时间/操作人/类型/关键词）。
- 只追加、无 `updated_at`/删除接口；应用层不提供 UPDATE/DELETE。样例审计 5 条来自原型 `seedAudit`，动作映射为 `QUESTION_RESOLVED / QUESTION_REPLIED`。

### 3.2 `astra-workbench`

#### `wb_event`
- 关键列：`code`（唯一，如 `YS-1102`）、`title`、`state`（可空展示状态）。
- 进展摘要、下一步、责任人、待处理标签等由工作台读模型基于「当前用户可读证据 + 问题 + 任务」推导，不直接落库；避免向无权用户泄露未读证据内容。

#### `wb_event_evidence`
- 关键列：`event_id`、`message_id`、`summary`、`stage`、`kind`、`use_type`（`NORMAL/CONTEXT_ONLY`）、`sort_order`；唯一键 `(event_id,message_id)`。
- 样例由 `A/events.js` 的 `points` 转换：`stage/kind` 保留原型阶段/类型；命中原型 `requires` 关系的消息标记 `CONTEXT_ONLY`（只读背景，不计进展、不可引用，对应原型 `use='context_only'`）；其余 `NORMAL`。
- 证据可见性：读取时以当前用户可读消息集合过滤（`chat_conversation_member`），不返回不可读消息的摘要。

#### `wb_question_thread`
- 关键列：`code`（唯一，`Q-*` / `ASK-*`）、`event_id`（可空=独立问题）、`title`、`question_text`、`asked_by`、`asked_at`、`source_conversation_id`、`anchor_message_id`、`assignee_id`、`status`、`kind`、`topic`、`department_id`（部门快照）、`resolved_at`、`verify_summary`。
- 状态枚举（保留原型 7 态，P0 强制流转见 §4）：
  `UNCLAIMED 待认领`、`OPEN 待回复`、`REPLIED 已回复·待确认`、`CONFIRMED 已确认收到`、`RESOLVED 已解决`、`REOPENED 重新处理中`、`PARTIAL 部分恢复·待验证`。
- 索引：`code` 唯一；`event_id`、`status`、`assignee_id`、`asked_by`、`source_conversation_id`、`anchor_message_id`、`(department_id,asked_at)`、`(kind,topic)`（支撑工作台筛选、P1 回顾/看板统计）。
- `kind` 默认 `咨询`（样例含 故障/资源/咨询）；`topic`、`verify_summary` 兼容样例与 P1 看板/回顾；`department_id` 为创建时的部门快照（样例取提问人部门），避免用户调部门影响统计。

#### `wb_question_source_message`
- 关键列：`question_id`、`message_id`、`sort_order`；唯一键 `(question_id,message_id)`。
- 样例同时纳入问题来源消息（anchor/sources）及样例答复消息；用于可见性与证据定位。

#### `wb_question_reply`
- 关键列：`question_id`、`message_id`（唯一：一条消息至多绑定一个问题）、`replied_by`、`created_at`。
- 业务落点（FR-MSG-10 / BR-14）：答复事务 = 写入 `chat_message` → 写 `wb_question_reply` → 将 `wb_question_thread.status` 置 `REPLIED` → 写 `audit_log`；普通消息不写本表、不改问题状态。
- 幂等：重复请求在消息侧命中 `chat_message_dedupe` 返回原消息，不再插入本表/不再重复改状态。
- 样例由原型问题答复与种子问题回复转换；原型中存在 8 条 `mid=''` 的本地模拟回复（无对应消息），跳过不伪造消息（详见 §7）。

#### `wb_task`
- 关键列：`code`（唯一，`TASK-*`）、`event_id`（NOT NULL）、`task_text`、`owner_id`（可空=待认领）、`status`（`UNCONFIRMED/ASSIGNED/COMPLETED`）、`due_text`（期限文本，兼容原型“12月2日中午前”）、`created_by`（可空）、`completed_at`。
- 状态映射：创建有负责人 → `ASSIGNED`，无负责人 → `UNCONFIRMED`；完成 → `COMPLETED`。P0 不提供编辑/改派 UI，样例可含已完成。

#### `wb_task_source_message`
- `task_id`、`message_id`、`sort_order`；唯一键 `(task_id,message_id)`；来源取原型的 `origin` + 有效 `dueMid`（排除 `*`）+ `doneMid` + `ackMid`。

#### `wb_personal_todo`
- 关键列：`user_id`、`task_id`、`todo_text`（VARCHAR 80，与接口/UI 限制 ≤80 字一致）、`due_date`（DATE，可空）。
- 唯一键 `(user_id,task_id)`：每人每任务一条；只影响本人视图，不修改任务状态/负责人。
- 应用校验：仅当任务 `owner_id=当前用户` 且未完成时可加入；`user_id` 只能取当前登录用户。

### 3.3 `astra-agent`

#### `agent_skill`
- 关键列：`name`（唯一）、`description`、`prompt_template`（TEXT）、`allowed_tools`（JSON 数组，P0 仅允许 6 个注册 Tool 名子集，应用层校验）、`enabled`、`created_by`。
- P0 仅管理员维护；停用/不存在不可执行；Skill 不改变权限校验。P1 的个人 Skill 分享/审核/版本/使用次数等字段届时新增（本版不预建）。
- 样例 3 条由原型 `seedSkills` 转换：工具白名单保留迁移前显式授权（`analyze_event/summarize_conversation/draft_reply`），Prompt 模板用原型 `tpl`。

#### `agent_model_config`
- 关键列：`config_key`（唯一，`default` 单例）、`base_url`、`model`、`api_key_encrypted`、`temperature`、`max_tokens`、`timeout_seconds`、`updated_by`。
- CHECK：`temperature 0~2`、`max_tokens 1~32768`、`timeout_seconds 1~600`。
- 无旧检索参数（topK/权重等）、无全局系统 Prompt 字段（基础 Prompt 为应用常量，场景 Prompt 在 `agent_skill.prompt_template`）。
- 样例插入 1 行：`base_url=https://api.deepseek.com/v1`、`model=deepseek-v4-pro`、`api_key_encrypted='ENCRYPTED_PLACEHOLDER_PLEASE_REPLACE_WITH_REAL_CIPHERTEXT'`，`updated_by=SA01`；实际密钥需服务端加密配置后覆盖。

#### `agent_session`
- 关键列：`user_id`、`title`、`context_refs`（JSON，最近上下文引用快照）；按用户隔离；索引 `(user_id,updated_at)`。

#### `agent_message`
- 关键列：`session_id`、`message_role`（`USER/ASSISTANT`）、`message_content`（MEDIUMTEXT）、`context_refs`（JSON，用户消息的 显式 结构化引用，可空）；索引 `(session_id,created_at,id)` 支持顺序读取。
- 用户消息与运行通过 `agent_run.input_message_id` 关联，助手最终消息通过 `agent_run.output_message_id` 关联（避免循环外键依赖）。

#### `agent_run`
- 关键列：`session_id`、`user_id`、`skill_id`（可空）、`run_status`（`RUNNING/WAITING_APPROVAL/SUCCEEDED/FAILED/CANCELLED/TIMEOUT`）、`input_message_id`、`output_message_id`、`context_refs`、`step_count`、`error_code/error_message`、`started_at/ended_at`。
- 约束/规则：同一用户跨会话同时最多一个活跃 Run（`RUNNING/WAITING_APPROVAL`，应用层锁/事务校验）；步数/超时由 Harness 控制并记录到 `step_count/error_*`。
- 索引：`(session_id,started_at)`、`(user_id,started_at)`、`run_status`、`skill_id`、输入/输出消息。

#### `agent_trace_event`
- 关键列：`run_id`、`seq`（唯一键 `(run_id,seq)`）、`trace_type`、`payload`（JSON，脱敏，不存模型私有推理原文）、`created_at`。
- 事件类型约定：`run_started / status / text_delta / text / tool_call / tool_result / approval_required / approval_decided / error / run_finished`；SSE 推送实时事件同时落库，支持会话内回看（FR-AGENT-03/08）。

#### `agent_tool_call`
- 关键列：`run_id`、`tool_name`、`arguments`（JSON）、`call_status`（`PROPOSED/PENDING_APPROVAL/APPROVED/REJECTED/EXECUTING/SUCCEEDED/FAILED/CANCELLED`）、`read_only`、`result_summary`、`result_data`（JSON，脱敏/引用摘要）、`error_message`、`created_at/started_at/ended_at`。
- 只读 Tool 直接执行（跳过审批状态）；写入 Tool 先写 `PENDING_APPROVAL` 并创建 `agent_tool_approval`，审批通过后 `EXECUTING → SUCCEEDED/FAILED`；主动拒绝时审批决定与工具状态均为 `REJECTED`。待审批时过期或取消 Run，审批决定为 `REJECTED`，工具状态为 `CANCELLED`。两种路径都不执行业务写入。

#### `agent_tool_approval`
- 关键列：`tool_call_id`（唯一）、`user_id`（Run 所属用户）、`decision`（`APPROVED/REJECTED`，`NULL`=待审批）、`decided_at`、`expires_at`（审批 TTL，建议 10 分钟）、`note`、`created_at`。
- 规则：仅 Run 所属用户可审批；一次审批只允许一次有效决策（幂等）；用户确认后写入领域表并记审计，取消/超时不得写入；审批执行写入在事务中，失败回滚不产生半成品。

---

### 3.3.1 Iter 3 迁移（V3）

- `agent_tool_call.arguments` 保留原始提案；允许缺少待补字段。`agent_tool_approval` 新增 `approved_arguments JSON NULL`。仅本人有效确认后保存经规范化的完整参数，与决定同事务、不可变。未决、拒绝、过期及迁移前历史行保持 NULL。修改字段由原提案与批准版本比对，审计及 SSE 不保存完整参数。不得自动回填或重新执行历史批准单。
- 上线前排空旧版本活跃写入并核查待审单；对仍有效的待审提案，确认时重新校验并写入批准版本。执行方不能用 NULL 回退执行原稿。按 `V3__approval_arguments.sql` 增量迁移，保留 V1/V2，同步独立建库快照与集成夹具。验证空库、V2 升级、旧记录可读、重复启动。回退前停止写入、核对在途决定，保留新增列和已批准值。
- 用户级互斥：在同一短事务内先按固定顺序锁定该用户 `agent_session` 行集合（含目标行，MySQL RR、用户索引范围锁），再用当前读检查该用户的 RUNNING/WAITING_APPROVAL、校验归属并插入；冲突整体回滚。所有创建路径同序，禁止只锁当前会话或依赖进程内标志。并发开新会话、删会话、死锁重试需实测，锁内不得请求模型。
- 消息快照复用 `idx_chat_message_conversation_time`，以 EXPLAIN 验证范围扫描。`query_workbench` 沿用字符串工具名和 JSON 白名单，不改存量 Skill 授权。卡片不建历史快照表，摘要不持久化整批原文或跨进程检查点。

## 4. 状态与枚举落库映射

| 业务枚举 | 表.列 | 值 | 说明 |
|---|---|---|---|
| 角色 | `iam_user.role` | `FRONTLINE/OPS/MANAGER/ADMIN` | 一线/运维/业务管理/系统管理员 |
| 账号状态 | `iam_user.status` | `ACTIVE/DISABLED` | 停用后不能登录/发送 |
| 会话类型 | `chat_conversation.conversation_type` | `DIRECT/GROUP` | 单聊/群聊 |
| 问题状态 | `wb_question_thread.status` | `UNCLAIMED/OPEN/REPLIED/CONFIRMED/RESOLVED/REOPENED/PARTIAL` | P0 强制流转：创建（无处理人 UNCLAIMED、有处理人 OPEN）、指派（→OPEN）、答复（→REPLIED）；其余保留样例与 P1 扩展 |
| 任务状态 | `wb_task.status` | `UNCONFIRMED/ASSIGNED/COMPLETED` | 无负责人/有负责人/已完成 |
| 证据使用方式 | `wb_event_evidence.use_type` | `NORMAL/CONTEXT_ONLY` | 只读背景不计进展、不可引用 |
| Agent 运行状态 | `agent_run.run_status` | `RUNNING/WAITING_APPROVAL/SUCCEEDED/FAILED/CANCELLED/TIMEOUT` | Harness 状态机 |
| Tool 调用状态 | `agent_tool_call.call_status` | `PROPOSED/PENDING_APPROVAL/APPROVED/REJECTED/EXECUTING/SUCCEEDED/FAILED/CANCELLED` | 写入 Tool 必须经审批 |
| 审批决定 | `agent_tool_approval.decision` | `NULL/APPROVED/REJECTED` | NULL=待审批。主动拒绝、过期、待审批时取消 Run 均记 REJECTED，按工具状态区分原因 |
| 审计结果 | `audit_log.result` | `SUCCESS/FAILED/DENIED` | 审计查询筛选维度 |

### 4.1 关键状态流转（与领域模型 §4 一致）

- **Question**：`UNCLAIMED --指派/认领--> OPEN`；`UNCLAIMED/OPEN/... --答复--> REPLIED`（不再区分正式答复）；其他状态（`CONFIRMED/RESOLVED/REOPENED/PARTIAL`）P0 保留枚举用于样例与 P1，不定义额外 API。
- **Task**：`UNCONFIRMED --指派--> ASSIGNED --完成--> COMPLETED`。
- **AgentRun / ToolCall / Approval**：见 `docs/domain-model.md` §3.4.4/§5.5；审批 `PENDING` 超时由 Harness/定时任务转为取消，SSE 通知 Agent/前端，不产生数据写入。
- **AuditLog**：只插入；无 update/delete。

---

## 5. 关键业务规则落点

| 规则 | 数据库/服务落点 |
|---|---|
| BR-02 权限：仅会话成员可读写 | `chat_conversation_member` + `iam_user.status`；所有消息/会话/证据查询先按当前用户成员关系过滤（服务端） |
| BR-04 回复校验（目标会话可写、引用证据同会话可读） | 服务层校验；`wb_question_reply.message_id` + `chat_message.reply_to_message_id` 记录；`wb_question_thread.status` 置 `REPLIED` |
| BR-08 审计 | `audit_log`；覆盖登录失败、账号启停/角色、Skill、模型配置、工作台答复发送、Agent 写入审批/执行、问题/任务创建等 |
| BR-10 模型 Key 不泄露 | `agent_model_config.api_key_encrypted`（密文）；接口仅返回掩码；前端无法读取密文 |
| BR-13 发送幂等 | `chat_message_dedupe` 唯一键 + 服务层查重/Redis 加速；重复返回已有消息 |
| BR-14 回复即已回复 | 答复事务更新 `wb_question_thread.status='REPLIED'`，无「正式答复」字段/开关 |
| 单聊唯一 | `chat_conversation.direct_key` 唯一键 + 服务层生成 `min:max` |
| 个人待办约束 | `wb_personal_todo` 唯一 `(user_id,task_id)`；服务校验任务负责人=当前用户且未完成 |
| 问题/任务可见性 | 服务端按来源消息所属会话成员关系过滤；不直接返回不可读消息摘要 |
| 管理员隔离 | 管理员接口只读/管理 `iam_* / agent_skill / agent_model_config / audit_log`；无业务消息表访问接口 |

---

## 6. 索引与性能说明

- 面向查询的索引已覆盖 P0 主要访问路径：
  - 会话列表：`chat_conversation_member.user_id` + `chat_conversation.last_message_at`；
  - 消息分页：`chat_message(conversation_id, sent_at, id)`；
  - 问题/任务列表：`wb_question_thread(event_id/status/assignee_id/asked_by)`、`wb_task(event_id/owner_id,status)`；
  - 问题答复统计/看板（P1）：`wb_question_thread(department_id, asked_at)`、`(kind, topic)`；
  - 审计筛选：`audit_log(occurred_at)`、`(actor_id,occurred_at)`、`(action_type,occurred_at)`、`request_id`；
  - Agent 回看：`agent_message(session_id, created_at, id)`、`agent_trace_event(run_id, seq)`、`agent_run(session_id, started_at)`。
- 10,000 条样例消息 + 825 条 mention 对小规模演示无压力；消息正文 `TEXT`、Agent 消息 `MEDIUMTEXT` 不建全文索引（P0 不做历史消息全文检索）。
- 后续若 P1 看板查询变重，可增加只读汇总表/物化视图，不改变 P0 表归属。

---

## 7. 样例数据（`database/02_seed_sample.sql`）

### 7.1 来源与转换口径

开发与测试直接使用 [02_seed_sample.sql](../database/02_seed_sample.sql)。下表记录当初转换样例数据时的字段来源，仅供核对数据沿革；导入不依赖已移除的脚本或双栏静态稿。

| 来源 | 目标表 | 数量 | 转换说明 |
|---|---|---|---|
| `chat-data.js` users | `iam_department` / `iam_user` | 6 部门 / 21 账号 | 20 个业务账号 + 内置管理员 `SA01`（`平台运维`，`ADMIN`，`is_builtin=1`）；角色中文映射为枚举；账号密码统一 BCrypt(`Astra@2026`)；leader 映射为 `leader_id` |
| `chat-data.js` conversations | `chat_conversation` | 16 | type `3`→GROUP、`2`→DIRECT；单聊 `direct_key=min:max`；`last_message_at` 取该会话最大消息时间 |
| `chat-data.js` members | `chat_conversation_member` | 86 | `cid/uid` 映射为 id；`joined` → `joined_at`；忽略原 `nick/left`（P0 无模拟离群） |
| `chat-data.js` messages | `chat_message` | 10,000 | 保留 `mid` 为 `code`；`reply` 映射 `reply_to_message_id`；按原顺序生成 id |
| messages `at` 字段 | `chat_message_mention` | 825 | 拆分 `U00x` 并映射为 `mentioned_user_id`，去重 |
| `A/events.js` catalog | `wb_event` | 43 | `code/title` |
| `A/events.js` points | `wb_event_evidence` | 324 | `summary/stage/kind`；命中 `requires` → `CONTEXT_ONLY`，否则 `NORMAL`；`sort_order` 按原点顺序 |
| catalog questions | `wb_question_thread` | 19 | `ASK-*`；文本取首条消息；有后续 mids → `REPLIED`；有处理人无回复 → `OPEN`；无处理人 → `UNCLAIMED`；`anchor_message_id/source_conversation_id` 取首条消息 |
| catalog 后续答复 mids | `wb_question_reply` | 部分 | 首条之后的 mids 写答复记录（消息已存在、未被占用时）；跳过 8 条无 `mid` 的模拟回复（见 §7.2） |
| seedThreads（`Q-101`~`Q-114`） | `wb_question_thread` / `_source_message` / `_reply` | 14 | 保留事件/标题/问题/提问人/处理人/状态/kind/topic/dept/resolvedAt/verify；来源 anchors 与回复 mids 写入关联；原型 `replies` 中 `mid` 存在于消息表时才写 `wb_question_reply` |
| `A/events.js` tasks | `wb_task` / `_source_message` | 27 / 38 | `doneMid` 有效 → `COMPLETED`；有 owner → `ASSIGNED`；否则 `UNCONFIRMED`；`due/dueMid/doneMid/ackMid/origin` 映射来源消息 |
| 原型 `seedSkills` | `agent_skill` | 3 | Prompt 模板取 `tpl`；`allowed_tools` 保留既有子集（SK-1: analyze_event+summarize_conversation；SK-2: analyze_event+draft_reply；SK-3: analyze_event+summarize_conversation）；`status` 映射 `enabled` |
| 原型 `seedAudit` | `audit_log` | 5 | 动作映射 `QUESTION_RESOLVED / QUESTION_REPLIED`；`Q-xxx` 写入 `target_code`，并映射问题内部 id 写入 `target_id`（如 `Q-102` → `target_id=21, target_code='Q-102'`） |
| 新增配置 | `agent_model_config` | 1 | `config_key=default`，DeepSeek 兼容地址/模型名；`api_key_encrypted` 为占位字符串，需服务端加密后覆盖 |

**空表**：`chat_message_dedupe`、`wb_personal_todo`、`agent_session`、`agent_message`、`agent_run`、`agent_trace_event`、`agent_tool_call`、`agent_tool_approval`（运行时生成，无需种子）。

### 7.2 已知转换取舍

1. 原型种子问题回复中有 8 条 `mid=''` 的本地模拟回复（如 Q-105），没有对应 `chat_message`，不伪造消息/不写 `wb_question_reply`；问题本身与状态保留。
2. 原型 `seedThreads` 中部分 question `sources` 含多个跨群锚点；均已检查消息存在并写入 `wb_question_source_message`，不存在则跳过并计入生成警告（本次 0 条）。
3. 原型部分事件状态（state）/进展摘要/下一步由规则引擎实时计算，样例 `wb_event.state` 留空，进展/下一步由后端读模型基于 `wb_event_evidence` 计算（DB 阶段不固化易泄露的汇总字段）。
4. 原型预设问句 `presets` 中的 `Q-101`~`Q-104` 与 seedThreads 重复，未重复插入；`A/events.js` 的依赖关系 `requires` 仅用于 `CONTEXT_ONLY` 标记（未单独建依赖表；若后续分析需要链式依赖，可在事件证据扩展 `depends_on` 关系或复用 JSON 字段并更新模型）。
5. 原型 `orders`（我的工单）、跨部门授权、模拟状态等已剔除，不导入。

---

## 8. 导入与验证

按 [导入指南](../database/README.md) 对空库运行 Flyway 后再导入样例。实测记录见 [验收门禁](acceptance-gates.md) §9。

- 样例账号：`U001`~`U020`（业务）、`SA01`（管理员），默认密码 `Astra@2026`（BCrypt）；上线/演示前建议修改。
- `agent_model_config.api_key_encrypted` 为占位符，不能直接调用模型；由系统管理员在后台配置或由部署脚本注入后使用。

---

## 9. 后续变更与 P1 预留

- **P1 个人记忆/偏好**：新增 `agent_user_preference`、`agent_user_memory`；
- **P1 个人 Skill**：在 `agent_skill` 增加 `owner_id / scope / scope_department_id / review_status / version / usage_count / last_used_at` 等字段（或迁移到独立表），新增审核记录；
- **P1 工作回顾/看板**：如需报告快照，新增 `wb_review_report`、`wb_review_note` 等只读聚合/快照表；看板优先基于现有表实时查询，必要时再建汇总表；
- **P1 消息增强**：附件/已读等如需，另增 `chat_message_attachment`、`chat_read_receipt`，不得在 P0 表硬塞模拟字段；
- **变更管理**：正式 Flyway 迁移脚本统一放在 `backend/astra-app/src/main/resources/db/migration/`（`V{n}__{description}.sql`，如 `V1__baseline.sql`、`V2__message_replay.sql`；由 `application.yml` 的 `classpath:db/migration` 加载）。`database/01_schema.sql` 与 `database/02_seed_sample.sql` 是设计基线/样例参考，不直接作为运行时迁移目录；不直接改已发布 DDL，表归属/前缀规则遵循 `AGENTS.md` 与 `docs/domain-model.md`。

---

## 10. 待评审点

| 编号 | 事项 | 当前设计/建议 |
|---|---|---|
| DB-01 | 主键使用 BIGINT 自增 + 业务编号（account/code）双列模式 | 已按此设计；前端/API 使用 `id`（业务编号用于展示/引用） |
| DB-02 | 跨模块物理外键 | 已建（47 个）保证完整性；如团队希望 0 跨模块 FK 可改为逻辑引用（不推荐，P0 数据量小） |
| DB-03 | 问题 7 态/任务 3 态保留 | 已有枚举/字段；P0 只实现创建/指派/答复（问题）与创建/指派/完成（任务 P0 不强制 UI） |
| DB-04 | 代码中生成 `message.code` 的规则 | 建议 `M` + yyyyMMdd + 序号或雪花段；需在步骤 5/6 确认唯一长度 ≤32 |
| DB-05 | 幂等 bucket 窗口大小与清理策略 | 默认 60 秒，Redis 加速；定时清理，保留 24h |
| DB-06 | 审批 TTL 具体值、超时由谁驱动 | 建议 10 分钟（A-05），由 Harness/定时任务扫描 `agent_tool_approval.expires_at` 并取消；步骤 6 技术方案确认 |
| DB-07 | `agent_skill.allowed_tools` JSON vs 关联表 | 当前 JSON（简单、白名单小）；如需按 Tool 统计/约束可改 `agent_skill_tool` 表（步骤 5 前可调整） |
| DB-08 | 原始样例 `requires` 依赖链是否入库 | 当前只转 `CONTEXT_ONLY`，未建依赖表；若 Agent 事件分析需要依赖链，可增 `wb_event_evidence.depends_on` 或 JSON 并更新领域模型 |
| DB-09 | `wb_event.state`/进展摘要等是否落库 | 当前不落库，由读模型计算；若性能需要可加只读快照/缓存（需保证按权限裁剪） |
| DB-10 | 样例用户密码/模型 Key 占位处理 | 样例统一 BCrypt(`Astra@2026`)、Key 占位；演示/测试环境按需覆盖，生产禁止沿用 |
