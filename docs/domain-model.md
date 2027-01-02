# Astra 领域模型与模块边界 · Iter 3

| 项目 | 内容 |
|---|---|
| 版本 | Iter 3（已确认的目标，交付进度见验收门禁） |
| 日期 | 2027-01-01 |
| 输入 | [需求规格](requirements.md)；静态稿不定义业务规则 |
| 目标 | 明确业务概念、聚合与规则、模块边界与依赖方向，作为数据库设计、API 设计、技术方案与并行分工的直接输入 |

> 约定：本文只描述领域与模块边界，不写表结构 DDL、接口路径/字段、Java 类名细节。具体表结构在步骤 4 设计，接口在步骤 5 设计。

---

## 1. 总体架构与模块划分

### 1.1 形态

- **后端**：Spring Boot 3 + Maven 多模块的**模块化单体**（单进程、单数据库实例、按模块分表），不拆微服务；未来需要时可按本模块边界拆分。
- **前端**：Vue 3 + TypeScript + Vite 独立工程（`astra-web`），只通过 REST/SSE 与后端交互，不包含业务规则。
- **Agent**：一个通用 Agent 运行时 + 业务左栏；场景能力全部通过 Tool 提供。

### 1.2 Maven 模块与职责

| 模块 | 职责（高内聚） | 不负责 | 对应分工 |
|---|---|---|---|
| `astra-common` | 公共契约：统一响应/分页结构、错误码、业务异常、`CurrentUser` 主体模型、通用工具、时钟 | 任何业务实体、数据库访问、业务规则 | 后端共用，由验收/技术负责人协调变更 |
| `astra-core` | **身份与权限**（登录/JWT/账号/角色/部门）、**通讯录**、**基础聊天**（会话、成员、消息收发/搜索）、**审计日志服务** | 事件/问题/任务/个人待办；Agent；工作台聚合视图 | 后端基础聊天业务负责人 |
| `astra-workbench` | **协同领域**（事件、事件证据、问题单、答复、任务、个人待办）及其核心规则；**工作台聚合读模型**（列表/详情/分类/搜索/分页/责任人/下一步等派生展示）；问题答复编排 | 账号/会话/消息存储（调用 core）；Agent 运行时 | 后端工作台业务负责人 |
| `astra-agent` | **Agent 运行时/Harness**（会话、运行、SSE、规划循环、Tool 注册与执行、审批、执行轨迹）、**Skill 管理**、**模型配置**、P1 的个人记忆/个人 Skill | 业务数据存储（通过 Tool 调用 core/workbench）；页面渲染 | 后端 Agent 业务负责人 |
| `astra-app` | Spring Boot 启动装配、Web 安全、JWT 过滤器、全局异常处理、CORS、OpenAPI 聚合、配置与 Docker 启动 | 业务逻辑、SQL、领域实体 | 验收/合并角色与后端负责人共同维护（保持很薄） |
| `astra-web`（非 Maven） | Vue 页面、路由、状态、组件、API 客户端、SSE 客户端、Figma 还原 | 权限校验、业务规则、数据拼装 | 前端负责人 |

### 1.3 依赖方向（严格单向，禁止循环）

```
                    ┌─────────────────────────────┐
                    │          astra-app          │  启动装配 / 安全 / 配置
                    └──────┬───────┬───────┬──────┘
                           │       │       │
                    ┌──────▼──┐ ┌──▼────┐ ┌▼───────────┐
                    │astra-   │ │astra- │ │astra-      │
                    │agent    │ │work-  │ │core        │
                    │         │ │bench  │ │            │
                    └──┬───┬──┘ └──┬────┘ └────┬───────┘
                       │   └───────┼───────────┘
                       │           │
                       └───────────┴──────────────► astra-common（所有模块可依赖）
```

| 模块 | 允许依赖 | 禁止依赖 |
|---|---|---|
| `astra-common` | 无（仅第三方基础库） | 所有业务模块 |
| `astra-core` | `astra-common` | `workbench`、`agent`、`app` |
| `astra-workbench` | `astra-core`（仅公开 Service 接口/DTO）、`astra-common` | `agent`、`app`、`core` 的内部实现（Mapper/Entity） |
| `astra-agent` | `astra-core`、`astra-workbench` 的公开接口/DTO、`astra-common` | `app`、其他模块内部实现 |
| `astra-app` | 全部模块 | — |
| `astra-web` | 后端 HTTP/SSE 契约 | 不依赖任何 Java 模块；不直接访问数据库 |

**边界约束（必须用 ArchUnit/Spring Modulith 测试固化）**：

1. 模块间只能通过 `api` 包中的接口与 DTO 调用；禁止注入其他模块的 Mapper/Repository，禁止直接操作其他模块的表。
2. 实体不跨模块暴露；跨模块返回 DTO/快照。
3. 数据库同一实例，但表按模块归属并加前缀：`iam_* / chat_* / audit_*`（core）、`wb_*`（workbench）、`agent_*`（agent）；跨模块只保存逻辑引用 ID，不建跨模块 Mapper 级联。
4. 事务边界在发起用例的模块（如问题答复的编排在 `workbench` 应用服务，事务内调用 `core` 的消息服务）；跨模块调用不反向回调。
5. 控制器归属各自模块（或统一在 `app` 但只做转发），一个模块的接口变更必须同步 OpenAPI 并通知前端/验收。

### 1.4 四项开发分工与模块归属

| 分工 | 负责模块/产物 | 主要边界 |
|---|---|---|
| 前端负责人 | `astra-web`、Figma 还原、API 客户端、前端测试 | 只消费接口；权限按钮仅做展示，不自行判权拼数据 |
| 后端基础聊天业务 | `astra-core`（身份、通讯录、会话、消息、审计服务）+ 参与 `astra-common` | 为 workbench/agent 提供稳定查询与命令接口 |
| 后端工作台业务 | `astra-workbench`（事件/问题/任务/待办规则 + 工作台查询/回复编排） | 负责工作台接口；调用 core 写消息/读用户，不反向依赖 agent |
| 后端 Agent 业务 | `astra-agent`（Harness、Tool、Skill、模型配置、运行追踪、SSE） | Tool 只能调用 core/workbench 的公开接口；不越权查库 |
| 验收与合并 | `astra-app` 装配、契约测试、E2E 回归、权限/边界测试、合并门禁 | 作为角色而不是业务模块；不把业务逻辑塞进 app |

> 合并门禁最少包含：模块依赖规则测试（ArchUnit）、后端单测、关键权限/幂等/审批用例、前端构建、契约冒烟；任何跨模块 `common` 改动需两个后端负责人互审。

---

## 2. 领域总览（限界上下文）

| 限界上下文 | 所属模块 | 核心概念 | 说明 |
|---|---|---|---|
| 身份与组织（Identity & Directory） | `astra-core` | User、Department、Role、AccountStatus、JWT | 登录、账号状态、角色、通讯录数据来源 |
| 聊天（Chat） | `astra-core` | Conversation、ConversationMember、Message、Mention | 会话/成员/消息/引用/搜索；消息发送幂等 |
| 协同工作台（Collaboration / Workbench） | `astra-workbench` | Event、EventEvidence、QuestionThread、QuestionReply、Task、PersonalTodo、Workbench 读模型 | 事件/问题/任务/待办规则 + 工作台 BFF 聚合 |
| Agent（Agent Runtime） | `astra-agent` | Skill、ModelConfig、AgentSession、AgentMessage、AgentRun、ToolCall、ToolApproval、AgentTraceEvent、Tool（注册表） | 单一 Agent 运行时、Tool 调用、写入审批、执行过程、SSE |
| 审计（Audit） | `astra-core`（服务） | AuditLog | 跨模块只追加留痕；所有模块通过审计接口写入 |

**明确不建模**（P0）：工单/Order、跨部门查阅申请/授权时间窗、通知/提醒任务、消息撤回/已读回执/附件、多租户/多组织、事件抽取自动规则、Demo 模拟状态。

---

## 3. 领域模型（实体、聚合、规则）

### 3.1 身份与组织（astra-core）

#### 3.1.1 实体

| 实体 | 关键属性 | 说明 |
|---|---|---|
| `Department` | id、name、sortOrder | 只读组织字典；通讯录左侧部门来源；P0 不提供部门增删改页面（种子导入） |
| `User`（聚合根） | id、account（登录名，唯一）、passwordHash、name、departmentId、position、role、status、leaderId、createdAt、updatedAt | 角色：`FRONTLINE / OPS / MANAGER / ADMIN`；状态：`ACTIVE / DISABLED`；`leaderId` 用于直属主管展示/通讯录 |
| `AuthToken`（非实体，JWT） | subject=userId、签发/过期时间 | 无状态访问令牌；服务端每次请求按 userId 加载当前账号状态与角色，不信任令牌里的旧角色/状态 |

#### 3.1.2 不变量与规则

- 账号名唯一；密码只存加盐哈希（BCrypt）；登录失败不泄露“账号是否存在”。
- `DISABLED` 账号：不能登录，已有请求被拒绝，不能发送消息；管理员停用/启停写入审计。
- 内置系统管理员不可被停用、不可删除；不允许移除最后一个 `ADMIN` 角色账号。
- 管理员角色隔离：`ADMIN` 不进入业务会话/工作台/Agent，不读取业务消息正文，不代发消息。
- 修改本人角色/停用等敏感操作需校验不能导致管理员空缺；角色/状态变更即时生效（每次请求重新读取当前用户状态）。
- 通讯录对业务用户可见；管理员仅可查看账号管理列表或按需求（D/N）决定是否开放通讯录只读。

#### 3.1.3 应用服务（概念）

- `AuthService`：login(account, password) → token + CurrentUser；logout 由前端清除（P0 无状态 JWT，如需黑名单后续 Redis）。
- `AccountAdminService`：分页搜索账号、启用/停用、修改角色（仅 ADMIN）。
- `DirectoryQueryService`：部门及人数、人员分页搜索、资料卡、群组（转 Chat 查询）、发起单聊（转 Chat）。
- `CurrentUser` 主体（`astra-common`）：userId、role、account、name、departmentId、status；`ACTIVE` 校验由安全过滤器统一做。

### 3.2 聊天（astra-core）

#### 3.2.1 聚合与实体

| 实体 | 关键属性 | 规则 |
|---|---|---|
| `Conversation`（聚合根） | id、type(`DIRECT`/`GROUP`)、name、createdBy、createdAt、lastMessageAt（派生/缓存）、members | 单聊双方唯一；群聊有名称；成员是读写权限唯一依据 |
| `ConversationMember` | conversationId、userId、joinedAt、（可选）role | 只有 `ACTIVE` 且为成员的请求可读写；同一会话同一用户唯一；P0 不提供退出/踢人/离群模拟 |
| `Message`（聚合根/实体） | id、conversationId、senderId、content（文本）、sentAt、replyToMessageId、mentions（userId 集合）、dedupeKey | P0 仅文本；引用目标必须属于同一会话且可读；@ 用户必须是当前活跃成员；发送人必须是活跃成员 |
| `MessageDedupe`（值对象/存储约束） | senderId、conversationId、replyToMessageId、contentHash、时间窗 | 见 BR-13：重复提交不重复落库，返回已有消息结果 |

#### 3.2.2 关键规则

- **可见性**：会话可见 ⇔ 当前用户是 `ACTIVE` 成员（管理员不参与）；消息查询只在可见会话内，支持按时间/游标分页。
- **会话排序**：按最后一条消息时间倒序；无消息会话按创建时间。
- **消息搜索**：`FR-MSG-09` 只做会话级搜索（会话名、业务编号、最近一条消息摘要关键字）；历史消息全文检索不在 P0。
- **发送幂等**（BR-13）：同一发送人、目标会话、引用、正文在幂等窗口内重复请求，不生成新消息并返回第一次的消息结果；前端双击/重试不产生重复消息。
- **问题答复联动**：`Message` 本身不感知问题单；`workbench` 的答复编排在事务中调用 `MessageCommand.send(...)` 并写入 `QuestionReply`、更新问题状态（见 §3.3、§5.3）。
- **@ 提及**：提交时只允许提及本会话的活跃成员，存储为提及用户 ID 集合；列表可按当前用户是否被 @ 过滤会话（`@我`）。
- **无 P0 能力**：撤回、已读回执、未读计数强一致、附件/图片/语音、编辑/删除、会商群自动创建。

#### 3.2.3 应用服务（概念）

- `ConversationService`：我的会话列表（含筛选/搜索/最后消息摘要）、会话信息（成员、可见消息数、相关事项由 workbench 提供）、获取或创建单聊、创建群聊（P0 种子/兼容，不强制提供 UI）。
- `MessageService`：分页拉取消息、发送消息（含幂等、@、引用校验）、按消息 ID 取可见消息（供工作台/Agent 引用与定位）。

### 3.3 协同工作台（astra-workbench）

#### 3.3.1 实体与聚合

| 实体 | 关键属性 | 说明/规则 |
|---|---|---|
| `Event`（聚合根） | id、code（业务编号如 `YS-1102`/`RW-1130`）、title、state（可选展示状态）、createdAt、updatedAt | 事件是协同容器；进展摘要/下一步/责任人由读模型基于可见证据、问题、任务计算或取导入快照；不向无权用户泄露 |
| `EventEvidence` | id、eventId、messageId、summary、stage/kind、use（`NORMAL`/`CONTEXT_ONLY`）、sortOrder | 关联可见消息作为证据；只返回当前用户可读会话中的证据；`CONTEXT_ONLY` 仅作背景，不算进展/不可引用（按原型口径） |
| `QuestionThread`（聚合根） | id、code（`Q-xxx`）、eventId（可空）、title、questionText、askedBy、askedAt、sourceConversationId、anchorMessageId、assigneeId（可空）、status、kind、topic、department（快照/可空）、resolvedAt、verifySummary、createdAt、updatedAt | 问题可挂事件或独立；`sourceMessageIds` 来源关系；状态见 §4.2 |
| `QuestionReply` | id、questionId、messageId、repliedBy、createdAt | 答复与消息一对一；由 workbench 答复编排在事务中将 core 产生的消息绑定到问题（core `Message` 不持有 `questionId`、不感知问题表）；每答复一条记录；答复内容从消息取（DB 阶段决定是否冗余摘要） |
| `Task`（聚合根） | id、code、eventId、text（说明）、ownerId（可空）、status、dueText（期限文本，可空）、createdBy、createdAt、updatedAt | 关联事件与来源消息集合；状态见 §4.2；`ownerId` 空表示待认领 |
| `PersonalTodo` | id、userId、taskId、text、dueText、createdAt、updatedAt | 仅本人可见；`(userId, taskId)` 唯一；仅当任务负责人=本人且任务未完成时允许加入；不改变 Task 状态/分配；`userId` 只能为当前用户 |
| 来源消息关联（关系表） | `QuestionSourceMessage(questionId, messageId)`、`TaskSourceMessage(taskId, messageId)` | 决定可见性与引用；DB 阶段可合并为通用关联表，但领域上按问题/任务归属 |

> 事件/问题的 `department`、`kind`、`topic` 字段兼容样例数据与 P1 看板；P0 创建时 `kind` 默认“咨询”、`topic` 可空，后续可按设计自动/手动分类。`QuestionReply` 不单独保存冗余正文（消息正文以 `Message` 为准）。

#### 3.3.2 可见性与“与我相关”

- **可读消息集合**：当前用户作为成员的所有会话中的消息（由 core 计算）。
- **证据/问题/任务可见**：
  - `EventEvidence`、`QuestionThread`、`Task` 至少关联一条当前用户可读消息（或由可读消息派生）才返回；
  - 没有关联消息的独立问题仅创建者/被指派者可视为可见（P0 样例均有 anchor 消息）。
- **Event 可见**：该事件至少有一条可见的 `EventEvidence`（或可见的问题/任务来源）；详情中只返回可见的部分。
- **“与我相关”**：`QuestionThread.askedBy = 当前用户` 或 `assigneeId = 当前用户`，或 `Task.ownerId = 当前用户`。
- **快捷筛选**：`awaitingReply` 要求 assigneeId 为本人且状态为 OPEN、REOPENED 或 PARTIAL；`myTasks` 要求 ownerId 为本人且未完成。先按可见性裁剪，再按关键词和快捷条件筛选，按列表行计数，最后分类分页。详情的「只看我的任务」仅按 ownerId。匹配数组按详情顺序给出，不因行的首个标签而遗漏其他匹配。
- **可见关系**：事件下问题与任务并列，答复从属于单个问题。不得按相同来源消息建立问题和任务的从属关系。处理经过只从可见的实际记录派生。问题没有可见原话时用问题正文及提问时间，不虚构原消息链接。跨会话答复按答复目标会话独立裁剪，不能从全局状态推断隐藏答复数量。
- **工作台读模型计算（BFF）**：不落库（或仅缓存），由 `WorkbenchQueryService` 实时组合：
  - 列表行：事件 id/编号/标题、待处理标签（等我答/等对方答/我要做）、进展摘要/问题摘要、下一步、责任人、证据时间、相关标记；
  - 详情：事件当前进展（取可见证据按规则汇总）、下一步、责任人、事件进展列表、问题与协作、任务与待办（含个人待办）、消息证据（可按会话/类型/时间展示）；
  - 责任人/下一步：由未完成任务负责人 → 未答复问题处理人 → “待认领/待核实”等规则推导；汇总逻辑在 workbench 领域服务内单元测试覆盖（不照搬前端 JS）。
- **分页/排序**：`与我相关` > `其他可见` > `全部` 分类由调用方选择；有用待处理优先、再按相关度/证据时间排序（具体排序可在设计阶段调整，需满足可复现测试）。

#### 3.3.3 问题与任务规则

- **QuestionThread 创建**（P0 来源）：
  - Agent `create_question` 写入 Tool（用户确认后）：指定标题/问题文本、关联事件（可空）、负责人（可空）、来源消息 ids；
  - 新问题状态：有处理人 → `OPEN`（待回复），无处理人 → `UNCLAIMED`（待认领）；
  - 校验来源消息当前用户可读、事件可见（若关联）、处理人为活跃业务用户；由系统分配业务编号。
- **QuestionThread 状态（简化后）**：
  - 创建：`UNCLAIMED` 或 `OPEN`；
  - 指派/认领：`UNCLAIMED → OPEN`（有 assignee）；
  - 答复：任何向该问题发出的答复 → `REPLIED`（已回复·待确认）；取消“正式答复”概念与可达性判断；
  - 其余状态（`CONFIRMED/RESOLVED/REOPENED/PARTIAL`）保留用于样例数据与 P1 确认/解决/重开流程；P0 不提供专门 UI/接口（可通过导入样例呈现；后续按 P1 扩展）。
- **答复流程（FR-WB-06 / FR-MSG-10 / BR-14）**：
  - 入口：事件或独立问题讨论下的就地答复，绑定当前问题；必须选择已有可写会话，不自动建群。详情不提供普通发送；`questionId` 为空的分支仅兼容旧调用；
  - 校验：当前用户可写目标会话；引用的证据（若有）属于目标会话且当前位置可读；校验失败不发送；
  - 由 workbench 编排并在**同一事务**中：调用 core `MessageCommand.send`（幂等发送普通消息，core 不接触 `wb_*` 表、不接收 `questionId`）→ 若 `questionId` 非空则写 `QuestionReply` 并把问题状态置为 `REPLIED` 并更新 `updatedAt` → 记录审计；
  - 重复提交按幂等规则返回已有结果，不重复创建 `QuestionReply`/状态变更；
  - 普通聊天消息（core 发消息接口或未经 workbench 问题答复编排）不改变问题状态。
- **Task 创建**（P0 来源）：
  - Agent `create_task` 写入 Tool（用户确认后）：任务说明、关联事件、负责人（可空）、期限文本（可空）、来源消息 ids；
  - 新任务状态：有负责人 → `ASSIGNED`，无负责人 → `UNCONFIRMED`（待认领）；
  - 校验同问题：来源消息可读、事件可见、负责人为活跃业务用户。
- **Task 状态**：`UNCONFIRMED → ASSIGNED`（指派）→ `COMPLETED`（完成）；P0 不做任务编辑/删除/改派专门 UI（数据样例可带已完成状态）；P1 回顾/看板按状态统计。
- **PersonalTodo**：仅针对 `ownerId = 当前用户` 且未完成任务可增加/编辑/取消；内容可改事项与期限，不影响任务；同一任务每人最多一条；不持久化“锁定字段/重新提取”原型细节（D/可选）。
- **来源消息查看**：证据/问题/任务的来源消息点击后在当前用户可读范围内返回前后消息；不可读返回拒绝，不显示摘录。

### 3.4 Agent（astra-agent）

#### 3.4.1 配置实体

| 实体 | 关键属性 | 规则 |
|---|---|---|
| `Skill`（聚合根） | id、name、description、promptTemplate、allowedTools（工具名集合）、enabled、createdBy、createdAt、updatedAt | P0 仅管理员维护；`allowedTools` 必须是已注册 Tool 子集；停用/不存在的 Skill 不可被 Agent 使用；Skill 不改变权限校验；P1 扩展 owner/scope/review/version/usageCount 等字段 |
| `ModelConfig` | id（单例）、baseUrl、model、apiKeyEncrypted、temperature、maxTokens、timeoutSeconds、updatedBy、updatedAt | P0 仅一组生效配置；API Key 服务端加密/掩码保存，任何 API 不返回明文；连通性测试真实调用模型服务；不包含旧检索参数；不设全局系统 Prompt 字段（基础提示词为应用常量，场景提示词在 Skill.promptTemplate） |

#### 3.4.2 运行时实体

| 实体 | 关键属性 | 规则 |
|---|---|---|
| `AgentSession`（聚合根） | id、userId、title、contextRefs（创建/最近上下文引用快照）、createdAt、updatedAt | 仅本人可访问；保留会话历史；可新建/删除；不同用户隔离 |
| `AgentMessage` | id、sessionId、role(`USER`/`ASSISTANT`)、content、runId（助手消息关联）、createdAt | 保存对话可见文本；用户消息可含 显式选择的结构化 contextRef（不解析为权限） |
| `AgentRun` | id、sessionId、userId、skillId（可空，空时通用六工具）、status、inputMessageId、contextRefs、startedAt、endedAt、errorCode、errorMessage、stepCount | 一次用户请求对应一个 Run；状态：`RUNNING / WAITING_APPROVAL / SUCCEEDED / FAILED / CANCELLED / TIMEOUT`；同一用户跨会话同时最多一个 RUNNING/WAITING_APPROVAL；有最大步数/超时保护 |
| `AgentTraceEvent` | id、runId、seq、type、payload（脱敏 JSON）、createdAt | 记录可回看的执行过程：`run_started`、`status`、`text_delta`/`text`、`tool_call`、`tool_result`、`approval_required`、`approval_decided`、`error`、`run_finished` 等；不保存模型私有推理原文（只存对外状态摘要） |
| `ToolCall`（`agent_tool_call`） | id、runId、toolName、arguments（JSON）、status、readOnly、resultSummary、resultData（脱敏/引用摘要，可空）、errorMessage、createdAt、startedAt、endedAt | 状态：`PROPOSED → PENDING_APPROVAL → APPROVED → EXECUTING → SUCCEEDED/FAILED`；只读 Tool 直接 `EXECUTING`；主动拒绝 → `REJECTED`，待审批时过期或取消 Run → `CANCELLED`；参数按 Tool schema 校验；执行上下文始终绑定当前登录用户 |
| `ToolApproval`（`agent_tool_approval`） | id、toolCallId、userId、decision（`APPROVED`/`REJECTED`）、decidedAt、approvedArguments（最终参数）、note（可空） | 仅 Run 所属用户可审批；一次 ToolCall 只允许一次有效决策（幂等：同参重试返回原结果，异参冲突）；确认后才真正执行写入 Tool；拒绝/超时返回拒绝结果给 Agent；全部写入审批与结果记审计 |
| `AgentContextRef`（值对象） | type(`EVENT`/`QUESTION`/`CONVERSATION`/`MESSAGE`)、id | 前端传 显式选择的类型与 id；服务端按当前用户重新校验可见性并解析；伪造/越权上下文一律拒绝；不能仅信任前端文本 |

#### 3.4.3 Tool 注册表（P0 六个）

| Tool 名 | 只读/写入 | 执行的领域服务（跨模块调用） | 关键权限/规则 |
|---|---|---|---|
| `query_workbench` | 只读 | `astra-workbench` 的 `WorkbenchQueryService` 查询端口 | 限类型、分类、快捷筛选、词及分页；与工作台口径一致，仅返回授权事实和结构化引用 |
| `analyze_event` | 只读 | `astra-workbench` 的 `WorkbenchQueryService`（事件详情/分析视图） | 只返回当前用户可见的事件/证据/问题/任务；忽略/拒绝不可见 eventId |
| `summarize_conversation` | 只读 | `astra-core` 的 `MessageQuery`（可见消息）+ LLM 总结 | 仅当前用户所属会话；可选 `messageIds` / `timeRange`；结果附引用消息编号或明确缺项 |
| `draft_reply` | 只读（生成草稿） | `astra-workbench` / `astra-core` 上下文查询 + LLM | 只生成草稿不发送；引用必须为当前用户可见消息；可在结果附建议受众/证据 |
| `create_question` | 写入（需审批） | `astra-workbench` 的 `QuestionCommandService` | 校验事件/来源消息可见、处理人有效；用户确认后执行；审计 |
| `create_task` | 写入（需审批） | `astra-workbench` 的 `TaskCommandService` | 校验事件/来源消息可见、负责人有效、期限格式；确认后执行；审计 |

- Tool 接口约定：`name + description + inputSchema(JSON Schema) + readOnly`；执行输入包含 `CurrentUser`、`ToolContext(runId, callId, approval)`；输出 `ToolResult(success, summary, data, refs)`；错误统一为结构化错误码/信息，供 Agent 与前端展示。
- 后续扩展 Tool（搜索消息、创建事件、看板问数等）只扩展注册表与对应模块服务，不改 Harness 主流程。
- **执行过程展示**：运行中通过 SSE 向前端推送 `AgentTraceEvent` 对应的流式事件（文本增量、状态、Tool 调用/结果摘要、审批请求、错误、完成）；每条先持久化再发布，支持会话内回看；对模型隐藏推理不展示。

#### 3.4.4 Harness 核心流程

1. 校验当前用户 `ACTIVE` 且非 `ADMIN`；解析可见引用并在用户维度互斥创建 Run。按 `(type,id)` 去重，省略继承、空数组清除、非空替换；新对话默认空。
2. 创建/复用 `AgentSession`，保存用户消息 `AgentMessage`，创建 `AgentRun`。
3. 未指定 Skill 时允许全部六个工具；显式指定时校验启用状态并仅取其白名单。空白名单禁止所有工具，既有 Skill 不自动扩权。
4. 进入循环（受最大步数/超时/Token 上限限制）：
   - 调用 OpenAI 兼容接口（流式，`base_url/model/api_key/temperature/max_tokens/timeout` 来自 `ModelConfig`）；
   - 若模型返回普通文本：流式输出并结束；
   - 若返回 Tool 调用：校验 Tool 在有效白名单且参数符合对应只读或写入提案 schema；只读 Tool 直接调用领域服务；写入 Tool 创建 `ToolCall(PENDING_APPROVAL)` 与 `ToolApproval`，Run 置 `WAITING_APPROVAL`，发送审批卡片事件后挂起；
   - 审批结果：
     - 本人补全并确认，事务保存最终参数与决定：`ToolApproval=APPROVED` → 执行写入领域服务（服务端再次校验权限/参数）→ 写 `ToolCall` 结果/审计 → 把结果追加给模型继续循环；
     - 用户拒绝：`ToolApproval=REJECTED` → `ToolCall(REJECTED)` → 把拒绝结果返回模型继续（或结束）；
     - 待审批时过期或取消 Run：`ToolApproval=REJECTED` → `ToolCall(CANCELLED)`，不执行写入。SSE 断连不改变审批状态。
5. 运行完成/失败/超时：更新 `AgentRun`、写入最终 `AgentMessage`、发送终止 SSE 事件、落 `AgentTraceEvent`，记录审计摘要。

**两阶段写入参数**：提案只接收该工具的已知字段，缺少必填值可以待补。非法 ID、越权、错误类型不作为缺失值放行。审批单固定工具和本人，编辑仅修改未提交表单。确认时校验完整参数与关系，失败不消费审批；成功后最终参数不可变，模型不能覆盖。执行者只从该批准版本取值。过期或取消不能转回待审批。

**引用边界**：输入引用只有事件、问题、会话和消息；输出 `ToolReference` 还允许任务，必须携带可见父事件。只读卡片不是输入引用，点击只导航。历史回答时间与当前概览更新时间分开，复查可见性后再展示。

**最终事件回答（#69）**：`tool_result.refs` 是候选。一个成功 Run 可在最终 `AgentTraceEvent` 中携带有序 `AnswerItem`，同一事件至多一项，每项至少一个有依据的 `AnswerSource`。关系只在本次回答内成立，不修改输入引用、任务归属或消息关联。复用现有 JSON 载荷，重放时按[当前权限裁剪](api-design.md#answer-items)。模型临时引用不入库。工作台来源消息可有时间、会话和发送人元数据；提问证据与原始提问的关系不得根据数组顺序推断。

#### 3.4.5 P1 扩展（本次不建表/不实现）

- `UserPreference` / `UserMemory`（个人记忆与偏好）；
- `Skill` 扩展字段（owner、scope=个人/部门/全员、reviewStatus、version、usageCount、lastUsedAt）与普通用户创建个人 Skill、管理员审核；
- 入口/快捷任务扩展（待办简报、我的需求、近 N 天快捷入口等）。

### 3.5 审计（astra-core）

#### 3.5.1 AuditLog

| 属性 | 说明 |
|---|---|
| id、occurredAt | 发生时间 |
| actorId（可空=系统） | 操作人用户 ID；Agent 写入为确认执行的用户 ID |
| actionType | 取值见 openapi.yaml 的 AuditAction，与 core.api.AuditAction 同步 |
| targetType / targetId / targetCode | targetType：目标类型（USER/CONVERSATION/MESSAGE/QUESTION/TASK/SKILL/MODEL_CONFIG 等）；targetId：目标内部数字主键（BIGINT，可空、多态不建外键）；targetCode：目标业务编号/名称（如 U011、Q-101、MA000001、TASK-001、SK-1、default） |
| summary | 脱敏摘要，不保存完整业务消息正文/密钥/Prompt 原文 |
| result | `SUCCESS / FAILED / DENIED`（可空） |
| requestId / traceId | 请求追踪 ID；Agent 相关可带 runId |
| detail | 可选脱敏 JSON（禁止存密码、明文 key、完整消息正文） |

规则：只追加，不提供修改/删除 API；管理员可按时间、操作人、动作/类型、关键字分页查询；保留期 ≥180 天（具体归档策略技术方案定）；业务模块通过 `AuditService` 写入，不直接操作审计表。

---

## 4. 状态与枚举汇总

### 4.1 账号 / 会话 / 消息 / Agent

| 枚举 | 值 | 说明 |
|---|---|---|
| `Role` | `FRONTLINE`、`OPS`、`MANAGER`、`ADMIN` | 对应一线员工/运维人员/业务管理人员/系统管理员 |
| `AccountStatus` | `ACTIVE`、`DISABLED` | 停用后登录/发送被拒绝 |
| `ConversationType` | `DIRECT`、`GROUP` | 单聊/群聊 |
| `MessageKind` | `TEXT` | P0 仅文本 |
| `AgentRunStatus` | `RUNNING`、`WAITING_APPROVAL`、`SUCCEEDED`、`FAILED`、`CANCELLED`、`TIMEOUT` | 运行态 |
| `ToolCallStatus` | `PROPOSED`、`PENDING_APPROVAL`、`APPROVED`、`REJECTED`、`EXECUTING`、`SUCCEEDED`、`FAILED`、`CANCELLED` | 只读 Tool 跳过审批；主动拒绝为 `REJECTED`，待审批时过期或取消 Run 为 `CANCELLED` |
| `ToolApprovalDecision` | `APPROVED`、`REJECTED` | 用户本人在左栏确认/取消 |
| `ApprovalMode`（Tool 定义） | `READ_ONLY`（自动执行）、`WRITE_REQUIRES_APPROVAL`（挂起确认） | P0 6 个 Tool 的读写属性见 §3.4.3 |

### 4.2 问题单与任务

**QuestionStatus**（保留原型 7 状态用于样例与 P1，P0 强制流转如下）：

| 状态值 | 中文 | P0 说明 |
|---|---|---|
| `UNCLAIMED` | 待认领 | 新建且无处理人；指派/认领后 → OPEN |
| `OPEN` | 待回复 | 新建有处理人或由待认领指派；答复后 → REPLIED |
| `REPLIED` | 已回复·待确认 | 任意答复后自动进入（不再区分正式答复） |
| `CONFIRMED` | 已确认收到 | P0 保留枚举（样例数据/后续确认操作）；不提供专门操作 |
| `RESOLVED` | 已解决 | P0 保留枚举（样例数据/P1 回顾/看板统计） |
| `REOPENED` | 重新处理中 | P0 保留枚举（样例数据/P1） |
| `PARTIAL` | 部分恢复·待验证 | P0 保留枚举（样例数据/P1） |

> 说明：P0 的“答复 → REPLIED”适用于所有非关闭状态；提问人追问不再自动回退状态（P0 简化）。确认/解决/重开/部分恢复的状态操作接口待 P1 或后续补充，避免现在发明不必要的工作流。

**TaskStatus**：

| 状态值 | 中文 | 流转 |
|---|---|---|
| `UNCONFIRMED` | 待认领 | 新建无负责人 |
| `ASSIGNED` | 已分配 | 新建有负责人或由待认领指派 |
| `COMPLETED` | 已完成 | 完成操作/样例导入（P0 不强制提供完成 UI） |

---

## 5. 关键用例的模块协作

### 5.1 登录与当前用户

1. 前端 `POST /api/auth/login` → `astra-app` 安全链放行 → `astra-core AuthService` 校验账号存在、状态 `ACTIVE`、密码哈希。
2. 失败：审计 `AUTH_LOGIN_FAILED`，统一错误提示；停用账号拒绝。
3. 成功：签发 JWT（仅含 userId 等最小声明）；后续每个请求由 `astra-app` 过滤器解析 token → 加载/校验当前用户状态与角色，构造 `CurrentUser` 放入请求上下文；角色/状态变更立即生效。
4. 管理员停用账号/改角色：`astra-core AccountAdminService` 校验内置管理员/最后一个管理员保护 → 更新 → 审计。

### 5.2 发送消息 / 会话搜索

1. `POST /api/conversations/{id}/messages`（示例）：`CurrentUser` 必须在目标会话且 `ACTIVE`；参数校验（非空文本、引用 id 同会话、@ 用户为活跃成员）。
2. 生成/接收幂等键（按 sender+conversation+replyTo+content 去重）→ 已存在返回原消息；否则写入 `Message` 与提及关系 → 更新会话 `lastMessageAt` → 审计 `MESSAGE_SENT`。
3. 返回消息 DTO（含 id、sender、time、replyTo 摘要、mentions 等）。
4. 会话搜索：`ConversationService` 在用户可读会话中按名称/编号/最后消息摘要过滤，分页返回。

### 5.3 工作台答复问题（核心跨模块用例）

```
前端(工作台回复区) → astra-workbench ReplyAppService
  1. 校验当前用户：ACTIVE、非 ADMIN、可写目标会话（调用 core 权限接口）
  2. 校验事件可见/问题可见/引用证据属于目标会话且可见；校验目标为已有可写会话（不建会商群）
  3. 事务开始：
       a. core.MessageCommand.send(currentUser, command)；命中则核对原关联，跳过 b～d
       b. 若 questionId 非空：workbench 写入 QuestionReply(questionId, messageId)
       c. 若 questionId 非空：QuestionThread.status = REPLIED, updatedAt = now
       d. 写审计 WORKBENCH_REPLY_SENT（目标为消息，关联问题编号写入脱敏摘要）
     commit
  4. 返回消息 + 问题最新状态
```

- 幂等：重复请求命中消息幂等，不重复写 `QuestionReply`、不重复推进状态、不重复审计（或审计幂等命中）。
- 若引用的是非本会话证据/不可读消息 → 在步骤 2 拒绝，不发送、不改状态。
- 模块边界：core 的 `POST /api/conversations/{conversationId}/messages` 只发送普通聊天消息（无 `questionId`）；绑定问题并推进状态只能走 `POST /api/workbench/replies`，由 workbench 编排 core 消息服务与自身问题表，避免 core 反向依赖/写入 `wb_*`。

### 5.4 Agent 事件分析（显式引用，只读）

```
前端左栏选择事件并提问“分析当前进展” + contextRef{type:EVENT, id:2}
→ POST /api/agent/sessions/{id}/runs（先建 Run，再按 runId 订阅流）
→ astra-agent:
  校验用户 ACTIVE/非 ADMIN → 解析 contextRef（调用 workbench 校验事件可见）
  → 创建 AgentRun / 绑定 Skill + 工具白名单
  → 调 LLM（OpenAI 兼容）→ LLM 返回 tool_call analyze_event(eventId)
  → Tool 白名单校验 + 参数校验 → 调用 workbench.WorkbenchQueryService.analyzeEvent(CurrentUser, eventId)
  → 返回可见进展/问题/任务/证据摘要（含 refs）
  → 记录 AgentTraceEvent(tool_call/tool_result) → SSE 推送状态
  → 把 ToolResult 作为 observation 回给 LLM → LLM 生成最终答复（流式文本）
  → 结束 Run：保存 AgentMessage、AgentTraceEvent、审计摘要；SSE 发送 run_finished
```

### 5.5 Agent 写入 Tool（审批挂起/恢复）

```
用户：“帮我给 YS-1102 创建一个任务：核对复测结果，负责人张涛”
→ LLM 返回 tool_call create_task(...)
→ Tool 定义 readOnly=false → 创建 ToolCall(PENDING_APPROVAL) + ToolApproval(PENDING)
→ Run 置 WAITING_APPROVAL；SSE 发送 approval_required {approvalId, tool, 摘要}
→ 前端左栏获取并展示可编辑审批卡片（工具名、事件/任务文本、负责人、关联消息）
→ 用户点击「确认执行」：POST /api/agent/approvals/{id}/confirm（JWT 必须为 Run 所属用户）
    → 校验审批人/单次有效/未过期/最终参数及权限，保存 approvedArguments → ToolApproval=APPROVED, ToolCall=APPROVED
    → 执行 TaskCommandService.create(CurrentUser, approvedArguments)（再次校验权限/事件/负责人）
    → 成功：ToolCall=SUCCEEDED，写审计 TASK_CREATED + AGENT_TOOL_APPROVED；记录 trace
    → Run 恢复：将结果回给 LLM 继续生成最终答复（SSE 继续流）
    → 若执行失败：ToolCall=FAILED，事务回滚无半成品；结果回给 LLM/报错
→ 用户主动拒绝：POST .../reject → ToolApproval=REJECTED, ToolCall=REJECTED，不写业务数据
   把拒绝结果回给 LLM（Run 可继续说明未执行）并写审计
```

- 审批只能由 Run 所属用户操作；同向同参重试返回原决策且不重复执行，异参确认返回 `409 CONFLICT`。反向请求、过期或取消 Run 后提交返回 `409 APPROVAL_ALREADY_DECIDED`。待审批时过期或取消 Run 记录 `ToolApproval=REJECTED` 与 `ToolCall=CANCELLED`。
- 写入 Tool 的实际执行必须复用 `workbench` 的领域命令服务，不在 Agent 模块直接写 workbench 表。

### 5.6 管理员配置与审计

- 模型配置：`astra-agent` 暴露管理员接口（通过 `astra-app` 安全链校验 `ADMIN`）→ 校验 URL/模型/key/参数 → 加密保存 API Key → 审计 `MODEL_CONFIG_UPDATED`；连通性测试真实请求并返回结果。
- Skill 管理：`astra-agent` `SkillAdminService`：CRUD/启停；校验白名单工具存在；写审计；停用/不存在不可执行。
- 审计查询：`astra-core` 暴露管理员接口分页/筛选查询；摘要/编号为主，不含正文/密钥；只读。

---

## 6. 模块接口（Ports）与并行开发约定

### 6.1 服务职责（跨模块签名见 core.api 和 workbench.api，接入见 parallel-development.md）

| 提供方 | 端口/服务 | 使用方 | 用途 |
|---|---|---|---|
| `astra-core` | `CurrentUserProvider` / SecurityContext | 全部 | 当前用户与权限校验 |
| `astra-core` | `UserDirectoryQuery` | workbench、agent、app | 用户/部门/角色/状态查询、通讯录 |
| `astra-core` | `ConversationQuery` / `MessageCommand` / `MessageQuery` | workbench、agent | 会话权限校验、发送消息、读取可见消息、幂等 |
| `astra-core` | `AuditService` | core、workbench、agent | 统一审计写入 |
| `astra-core` | `AccountAdminService` | app/controller | 账号启停、改角色、列表 |
| `astra-workbench` | `WorkbenchQueryService` | controller、agent | 工作台列表/详情/证据/分析视图（当前用户可见） |
| `astra-workbench` | `QuestionCommandService` / `TaskCommandService` / `PersonalTodoService` / `WorkbenchReplyService` | controller、agent | 问题/任务创建、个人待办、答复编排 |
| `astra-agent` | `AgentChatService` / `AgentApprovalService` | controller | 发起/恢复 Agent 运行（SSE）、审批 |
| `astra-agent` | `SkillAdminService` / `ModelConfigService` | admin controller | Skill 与模型配置管理 |
| `astra-agent` | `ToolRegistry` | 内部 | 注册/查找 ToolDefinition + Handler；P0 注册 6 个工具 |

### 6.2 并行开发依赖顺序（降低互相阻塞）

1. **先冻结公共契约**：`astra-common` 错误码/响应/`CurrentUser`；`astra-core` 对外接口签名与 DTO（可先 mock 实现）；OpenAPI 骨架与前端 mock。
2. **core** 优先完成认证/账号/通讯录/会话/消息基础能力（其他两个后端模块都依赖它）；可先交付接口 + 单元测试，再补细节。
3. **workbench** 与 **agent** 并行：
   - workbench 基于 core 接口开发领域与读模型；
   - agent 用 Tool 接口抽象 + 假 Tool/假 LLM 完成 Harness/SSE/审批流程，待 workbench/core Tool 就绪后接入真实服务。
4. **前端** 基于 OpenAPI mock 开发页面与交互（Figma 设计稿）；接口联调按模块推进：core → workbench → agent。
5. **验收/合并** 从第一天起建立 CI：ArchUnit 边界测试、后端单测、前端构建、接口契约冒烟；每个模块合并前跑对应检查。

### 6.3 关键并发/一致性规则

- 消息幂等唯一约束（DB 唯一索引或等价的 Redis+DB 方案，DB/技术方案阶段定）。
- 审批单次有效，ToolCall 状态机乐观锁/条件更新，防并发重复执行写入。
- 同一用户跨 Agent 会话 同时只允许一个活跃 Run（`RUNNING/WAITING_APPROVAL`）。
- `PersonalTodo` 对 `(userId, taskId)` 唯一。
- 单聊会话对无序用户对 `(minUserId,maxUserId)` 唯一（业务唯一约束，DB 层用唯一键/方向字段实现）。
- 所有写用例在服务端从 `CurrentUser` 取身份，禁止信任请求体里的 actorId 用于权限判断。

---

## 7. 数据库设计输入（模块 → 候选表）

> 仅列出实体清单与归属，字段/索引/约束在步骤 4 设计。

| 模块 | 候选表（逻辑名） | 备注 |
|---|---|---|
| core | `iam_department`、`iam_user`、`chat_conversation`、`chat_conversation_member`、`chat_message`、`chat_message_mention`（可 JSON/关联表）、`chat_message_dedupe`（可并入消息唯一索引/Redis）、`audit_log` | 账号状态/角色、单聊唯一、消息分页索引、审计筛选索引 |
| workbench | `wb_event`、`wb_event_evidence`、`wb_question_thread`、`wb_question_source_message`、`wb_question_reply`、`wb_task`、`wb_task_source_message`、`wb_personal_todo` | 问题状态、来源消息可见性查询、任务/个人待办约束；样例数据导入字段 |
| agent | `agent_skill`、`agent_model_config`、`agent_session`、`agent_message`、`agent_run`、`agent_trace_event`、`agent_tool_call`、`agent_tool_approval` | 运行/审批/轨迹查询索引；P1 个人记忆/个人 Skill 字段待后续 |
| P1（预留，不建表） | `wb_review_*`（报告快照/补充）、`dash_*`（如需物化）、`user_preference`、`user_memory` | 后续迭代 |

**样例数据导入**：开发与测试使用 [SQL 样例](../database/02_seed_sample.sql)，来源及映射见[数据库设计 §7](database-design.md)。静态稿不提供业务数据。

---

## 8. 待确认/留给后续设计阶段的问题

| 编号 | 事项 | 建议/默认 |
|---|---|---|
| D-01 | 部门是否单独建表 | 建议 `iam_department` 简单字典表（id/name/sortOrder），User 外键引用，便于通讯录与后续扩展 |
| D-02 | Question/Task 的状态枚举是否保留全部 7/3 种 | 保留枚举与样例数据兼容；P0 只实现创建/指派/答复流转，其余状态操作在 P1 细化 |
| D-03 | 历史消息全文检索 | P0 不做（FR-MSG-09 仅会话级搜索）；后续可接入全文索引 |
| D-04 | 消息实时到达（WebSocket vs 轮询） | 留在技术方案阶段决定；领域模型不依赖具体通道 |
| D-05 | JWT 存放方式（Authorization Bearer vs HttpOnly Cookie） | 技术方案阶段定；服务端始终按 userId 实时校验状态/角色 |
| D-06 | 审批超时时间与取消策略 | 建议前端可取消、后端审批有 TTL（例如 10 分钟）与 Run 超时统一；技术方案确认 |
| D-07 | 事件状态/进展汇总是否持久化快照 | 建议先由读模型从可见证据计算；若性能需要可加只读缓存/物化，避免跨权限泄露 |
| D-08 | 样例数据中的 `kind/topic/department/verifySummary` 等字段 | 保留为兼容字段进入 `wb_question_thread`；P0 创建问题默认 `kind=咨询`，分类规则后续迭代 |
| D-09 | 管理员的部门选项 | #72 由 core 管理账号列表提供所属部门 id 和名称，无需业务通讯录权限。先按筛选条件取交集，再分页；选项和统计不随分页变化。 |
| D-10 | P1 个人记忆/个人 Skill 的存储与审核流 | P1 阶段单独细化，不影响 P0 表结构（`Skill` 预留扩展方向） |

---

## 9. 与需求追踪

| 需求域 | 主要模块 | 关键实体/服务 |
|---|---|---|
| FR-AUTH-* / FR-ADMIN-01/05 | `astra-core` / `astra-app` | User、Department、AuthService、AccountAdminService、CurrentUser |
| FR-MSG-* | `astra-core` | Conversation、ConversationMember、Message、ConversationService、MessageService、MessageDedupe |
| FR-DIR-* | `astra-core` | User、Department、DirectoryQueryService + ConversationService（发起单聊） |
| FR-WB-* | `astra-workbench`（调用 core） | Event、EventEvidence、QuestionThread、QuestionReply、Task、PersonalTodo、WorkbenchQueryService、ReplyAppService、Question/TaskCommandService |
| FR-AGENT-*（P0） | `astra-agent`（调用 core/workbench） | Skill、ModelConfig、AgentSession/Message/Run/TraceEvent、ToolCall、ToolApproval、ToolRegistry、AgentChatService |
| FR-ADMIN-02/03 | `astra-agent` | SkillAdminService、ModelConfigService |
| FR-ADMIN-04 | `astra-core` | AuditLog、AuditService、AdminAuditQuery |
| FR-REVIEW-* / FR-DASH-* / FR-AGENT-P1-* | P1（后续设计） | 基于 P0 数据模型只读聚合；P1 再增必要表 |

---

## 10. 下一步

1. 评审本文件，重点确认 §8 的 D-01～D-10 与模块边界是否接受（尤其 `astra-core` / `astra-workbench` 的职责切分与 Tool 接口归属）。
2. **页面与交互设计**以 `docs/requirements.md` 和本领域模型为准；双栏视觉参考见[图号索引](prototype-inventory.md)。
3. 同步开展步骤 4（数据库设计，按 §7 实体与模块归属）与步骤 5（OpenAPI 契约），两边用 §5 的关键用例做交叉校验。
