# Astra API 接口契约说明 · Iter 3

| 项目 | 内容 |
|---|---|
| 版本 | v0.4.1（#69、#72 目标，交付进度见验收门禁） |
| 日期 | 2027-01-02 |
| 契约文件 | **`docs/openapi.yaml`**（OpenAPI 3.0.3） |
| 输入 | `docs/requirements.md`、`docs/domain-model.md`、`docs/ui-design.md`、`docs/database-design.md`、`docs/technical-design.md` |
| 配套验证 | 在 frontend 执行 `npm run api:check`，输出当前操作、模型和引用计数 |

> 本文件是 `openapi.yaml` 的阅读说明与补充约定（错误码、SSE 事件 payload、权限/幂等口径、需求追踪）。字段/路径以 `openapi.yaml` 为准。

---

## 1. 通用约定

### 1.1 鉴权与角色

- 除 `POST /api/auth/login` 外所有接口要求 `Authorization: Bearer <JWT>`；SSE 同样使用 Authorization header（前端通过 `fetch-event-source` 携带，token 不进 URL）。
- 角色：`FRONTLINE`（一线员工）、`OPS`（运维人员）、`MANAGER`（业务管理人员）、`ADMIN`（系统管理员）。
- 管理员接口 `/api/admin/**` 仅 `ADMIN` 可访问；管理员不调用业务会话/工作台/Agent 接口（服务端按角色拒绝或按隔离约束处理）。
- 业务用户的会话/消息/工作台可见性由服务端按会话成员关系与消息可见性实时计算；前端隐藏按钮不代表授权。
- 账号 `DISABLED` 即使持旧 token 也被拒绝（每次请求重新加载当前用户状态/角色）。

### 1.2 响应包裹与错误

- 同步 JSON 接口统一响应：`{ "code": "OK", "message": "成功", "requestId": "req_...", "data": ... }`；删除/退出等无数据接口 `data: null`。
- 失败：使用有意义的 HTTP 状态码 + `ApiError` `{ code, message, requestId, details? }`；`message` 为可直接展示的中文提示，不含堆栈/SQL/密钥。
- 错误码（与 astra-common 的 `ErrorCode` 同步校验）：

| HTTP | code | 场景 |
|---|---|---|
| 400 | `BAD_REQUEST` / `VALIDATION_ERROR` | 参数缺失/格式/长度错误 |
| 401 | `UNAUTHORIZED` / `TOKEN_EXPIRED` / `AUTH_ACCOUNT_DISABLED` | 未登录、凭据或令牌无效、令牌过期、已核实身份的停用账号 |
| 403 | `FORBIDDEN` | 角色不足、非会话成员、证据/事件不可见、管理员越界等 |
| 404 | `NOT_FOUND` | 资源不存在或对当前用户不可见（避免泄露存在性） |
| 409 | `CONFLICT` / `APPROVAL_ALREADY_DECIDED` / `AGENT_RUN_ACTIVE` | 业务冲突；审批已处理/过期；同用户已有活跃 Run |
| 429 | `RATE_LIMITED` / `AGENT_BUSY` | 登录限流、Agent 线程池/并发超限 |
| 500 | `INTERNAL_ERROR` / `LLM_UPSTREAM_ERROR` | 服务内部错误；模型上游异常（Agent 场景可读提示） |

### 1.3 分页、搜索、时间

- 列表接口 `page` 从 1 开始、`pageSize` 默认 20、最大 100；响应 `{ items, page, pageSize, total }`。
- 消息游标 `beforeId` 与 `afterId` 互斥（同时传返回 400），limit 默认 60、最大 100。无游标取最近一页，beforeId 向旧拉，afterId 向新拉，均不含游标，页内按 id 升序。hasMore 表示请求方向还有数据，向旧用 nextBeforeId、向新用 nextAfterId。
- q 搜索范围见 OpenAPI 公共参数。工作台先做权限裁剪，再搜索、统计 counts，最后分类和分页。total 是当前分类总数。按 pending、related、evidenceTime 降序（空值最后），再按 itemType、itemId 升序。详情返回可见集合，P0 暂不截断问题、任务和证据，避免遗漏事项。Agent 历史用 beforeMessageId 向前翻页。
- 时间使用 RFC 3339 带偏移的 date-time，例 `2026-11-03T11:19:00+08:00`。Java 传 OffsetDateTime，MySQL DATETIME 按 Asia/Shanghai 解释，纯日期为 yyyy-MM-dd。
- ID 为数据库自增 `BIGINT`；业务编号（`account/code`）在响应中返回用于展示与引用。

### 1.4 幂等与并发

- 聊天和工作台回复均执行 BR-13。发送人、会话、引用、正文在 60 秒内相同需查重；可额外传 X-Idempotency-Key（同一发送人和会话下原请求键保留 24 小时，重试复用该键）。完整请求相同返回 200、同一 message.id、deduplicated=true；不同入口、问题、引用证据或提及等参数冲突返回 409 CONFLICT，不补绑或谎报成功。首次成功 deduplicated=false。详见技术方案 §3.4。
- 审批仅限本人。确认同参幂等，异参、反向、已过期或取消后确认返回 409。过期记 REJECTED，工具置 CANCELLED；主动拒绝工具置 REJECTED。等待不计入执行时间，独立有效 10 分钟。
- 同一用户跨会话最多一个 `RUNNING/WAITING_APPROVAL`，违反返回 `409 AGENT_RUN_ACTIVE`，通过 `GET /api/agent/runs/active` 恢复。
- 问题答复：只能通过 `POST /api/workbench/replies`（绑定 `questionId`）完成：由 workbench 编排，在同一事务内调用 core 发送普通消息 + 写 `wb_question_reply` + 将问题状态置 `REPLIED`；`POST /api/conversations/{conversationId}/messages` 是 core 的普通聊天接口，不接收 `questionId`、不访问工作台表、不改变问题状态。

---

## 2. 接口清单与需求追踪

> 详细请求/响应字段见 `docs/openapi.yaml`；此处按模块列出操作与主要 FR 映射。

### 2.1 Auth（3）

| 方法与路径 | 说明 | 需求 |
|---|---|---|
| `POST /api/auth/login` | 账号密码登录，返回 JWT、过期时间、当前用户资料 | FR-AUTH-01/02/04 |
| `GET /api/auth/me` | 当前登录用户信息 | FR-AUTH-04、AUTH-02 |
| `POST /api/auth/logout` | 退出（前端清 token；服务端记审计） | FR-AUTH-02 |

登录时仅在密码正确后允许返回 `AUTH_ACCOUNT_DISABLED`。密码错误和账号不存在统一返回 `UNAUTHORIZED`。会话恢复时，仅对令牌有效且当前账号已停用的请求返回 `AUTH_ACCOUNT_DISABLED`，前端清除原会话并显示停用状态。过期令牌沿用 `TOKEN_EXPIRED`。

### 2.2 Directory（4）

| 方法与路径 | 说明 | 需求 |
|---|---|---|
| `GET /api/directory/departments` | 部门及人数 | FR-DIR-01 |
| `GET /api/directory/users` | 人员列表/搜索（q、departmentId、分页） | FR-DIR-01/03 |
| `GET /api/directory/users/{userId}` | 资料卡（含共同可见群聊） | FR-DIR-04 |
| `GET /api/directory/groups` | 当前可读群聊（搜索/分页） | FR-DIR-02 |

### 2.3 Chat（8，含 SSE）

| 方法与路径 | 说明 | 需求 |
|---|---|---|
| `GET /api/conversations` | 我的会话列表（filter=all/group/dm/at、q、分页） | FR-MSG-01/02/09 |
| `GET /api/messages/candidates` | 可见消息候选，按 `q` 匹配编号或正文，可带 `conversationId`，分页 | FR-MSG-12、FR-AGENT-01/06 |
| `POST /api/conversations/direct` | 获取或创建与指定用户单聊（通讯录/资料卡「发消息」入口调用） | FR-DIR-05、FR-MSG |
| `GET /api/conversations/{conversationId}` | 会话信息（成员、可见消息数） | FR-MSG-06 |
| `GET /api/conversations/{conversationId}/messages` | 会话消息游标分页 | FR-MSG-03 |
| `POST /api/conversations/{conversationId}/messages` | 发送普通聊天消息（正文、引用、@；不含 questionId、不改问题状态；幂等） | FR-MSG-04/05/11 |
| `GET /api/messages/{messageId}` | 可见消息及前后上下文（来源消息查看/定位） | FR-MSG-07、FR-WB-08 |
| `GET /api/chat/stream` | 聊天 SSE 通知（`message.created` 等） | 实时通道（技术方案 §5） |

会话列表和聊天 SSE 对未认证请求返回 401，对已认证的系统管理员返回 403 `FORBIDDEN`。SSE 拒绝响应在建流前返回 JSON 错误体，客户端收到 403 后停止重连。

### 2.4 Workbench（8）

| 方法与路径 | 说明 | 需求 |
|---|---|---|
| `GET /api/workbench/conversations/{conversationId}/questions` | 会话弹层相关事项分页，含可见答复消息 ID；与 core 会话信息独立加载 | FR-MSG-06、FR-WB-05 |
| `GET /api/workbench/events` | 分类、q、分页，可叠加 `quickFilter=awaitingReply` 或 `myTasks`，返回匹配 ID | FR-WB-01～04/12 |
| `GET /api/workbench/candidates` | `type=EVENT` 或 `QUESTION`，按 `q` 分页查找可见对象 | FR-WB-09、FR-AGENT-01/06 |
| `GET /api/workbench/events/overviews` | `eventIds=2,7`，每批 1～20 个去重 ID，按序返回可见子集 | FR-WB-13、FR-AGENT-05 |
| `GET /api/workbench/items/{itemType}/{itemId}` | 事件/独立问题详情（进展、问题、任务、证据、个人待办） | FR-WB-05 |
| `POST /api/workbench/replies` | 就地答复，带当前问题、已有可写会话及可选证据；仅旧调用兼容无问题 | FR-WB-06、FR-MSG-10 |
| `PUT /api/workbench/tasks/{taskId}/personal-todo` | 加入/编辑个人待办 | FR-WB-07 |
| `DELETE /api/workbench/tasks/{taskId}/personal-todo` | 取消个人待办 | FR-WB-07 |

### 2.5 Agent（12）

| 方法与路径 | 说明 | 需求 |
|---|---|---|
| `GET /api/agent/sessions` | 我的历史会话（分页） | FR-AGENT-01/08 |
| `POST /api/agent/sessions` | 新建会话 | FR-AGENT-01 |
| `GET /api/agent/sessions/{sessionId}` | 会话详情与消息历史 | FR-AGENT-01/08 |
| `DELETE /api/agent/sessions/{sessionId}` | 删除自己的会话历史 | FR-AGENT-01 |
| `POST /api/agent/sessions/{sessionId}/runs` | 创建运行（content、contextRefs、可选 skillId） | FR-AGENT-01/04 |
| `GET /api/agent/runs/active` | 本人活跃 Run 及 sessionId，没有时 `data=null` | FR-AGENT-10 |
| `GET /api/agent/runs/{runId}/stream` | SSE 流式输出 + 执行过程（`afterSeq` 回放重连） | FR-AGENT-02/03 |
| `GET /api/agent/runs/{runId}` | 运行状态与轨迹事件（兜底/回看） | FR-AGENT-03/08/09 |
| `POST /api/agent/runs/{runId}/cancel` | 取消运行（含审批等待） | FR-AGENT-04/09 |
| `GET /api/agent/approvals/{approvalId}` | 本人未决表单，含工具、已知字段、待补字段和到期时间；`Cache-Control: no-store` | FR-AGENT-06 |
| `POST /api/agent/approvals/{approvalId}/confirm` | 可带完整最终参数；用户本人确认执行 | FR-AGENT-06 |
| `POST /api/agent/approvals/{approvalId}/reject` | 用户取消写入 Tool | FR-AGENT-06 |

> 通用 Agent 默认六个工具，指定 Skill 取其启用白名单；`query_workbench`、`analyze_event`、`summarize_conversation`、`draft_reply` 只读，`create_question`、`create_task` 写入需本人审批。不暴露任意 Tool 调用接口。

### 2.6 Admin（11）

| 方法与路径 | 说明 | 需求 |
|---|---|---|
| `GET /api/admin/users` | 账号列表/统计/搜索（q、departmentId、role、status、分页） | FR-ADMIN-01 |
| `PATCH /api/admin/users/{userId}/status` | 启用/停用账号（内置管理员不可停用） | FR-ADMIN-01、FR-AUTH-03/05 |
| `PATCH /api/admin/users/{userId}/role` | 修改角色（不能移除最后一个 ADMIN） | FR-ADMIN-01 |
| `GET /api/admin/skills` | Skill 列表 | FR-ADMIN-02 |
| `POST /api/admin/skills` | 新建 Skill（名称/说明/提示词模板/工具白名单/启停） | FR-ADMIN-02 |
| `PUT /api/admin/skills/{skillId}` | 编辑 Skill | FR-ADMIN-02 |
| `PATCH /api/admin/skills/{skillId}/enabled` | 启停 Skill | FR-ADMIN-02 |
| `GET /api/admin/model-config` | 获取模型配置（Key 脱敏） | FR-ADMIN-03、BR-10 |
| `PUT /api/admin/model-config` | 更新模型配置（apiKey 可省略不修改） | FR-ADMIN-03 |
| `POST /api/admin/model-config/test` | 连通性测试（可传临时参数，不返回 Key） | FR-ADMIN-03 |
| `GET /api/admin/audit-logs` | 审计日志（时间/操作人/类型/关键词/分页，只读） | FR-ADMIN-04 |

---

### 2.7 调用约定（OpenAPI 0.4.1）

- [#72](https://github.com/zxyzsszws/Astra-Ultra/issues/72)：仅 ADMIN 查询账号。先按正整数 `departmentId` 精确匹配，与其他条件取交集，再计数和分页；非法值 400，合法无命中 200 空页。`total` 为命中数；`stats` 仍为全量。每页含相同的 `departmentOptions`（所有账号所属部门，含停用，按 id 去重升序，仅 id/name；无部门时 `[]`）。不增加通讯录权限。先部署 core，再启用前端；缺字段的旧响应禁用部门选择，若已选条件在切换版本后无法兑现则提示重置，不能展示成筛选成功。
- Skill 更新沿用 `SkillUpsertRequest`。必须显式传 `allowedTools`，空数组保留为零授权，不得解释为未指定 Skill；存量授权不随工具注册自动增长。编辑历史长值不得截断。

- 候选复用 `q/page/pageSize`，先裁剪权限再分页、计数。会话用原 `listConversations`；消息正文检索由 Core 完成。定位即使命中缓存也要重新请求 `GET /api/messages/{messageId}`。稳定摘要分页只在 Java 公开端口提供。
- 快捷筛选与分类、关键词取交集。`counts` 在分类和分页前计算，同一事件只占一行。`matchedQuestionIds`、`matchedTaskIds` 只控制导航，与刚取回的可见 ID 取交集；数据变化时刷新。就地答复固定当前问题 ID，禁止由筛选覆盖。现行详情无普通发送，兼容旧调用时省略 `questionId` 仍不改状态。
- `WorkbenchDetail.updatedAt` 与概览按相同可见数据计算；问题来源用 `sourceMessageIds` 关联 `sources`。仅当可确定唯一来源会话且已从会话列表或详情取得 `canSend=true` 时默认选中。旧响应缺字段时不推定目标可写。切换时清除跨会话引用，发送时服务端重新校验。
- #69 A1/A2：`WorkbenchDetail.updatedAt`、`EventOverview.conversationName` 无值时省略，必需且可空的 `eventId/eventCode` 等仍返回 null。`SourceMessageRef` 可补 `sentAt/conversationName/senderName`；由 workbench 用可见证据和 core 公开服务批量取得，不猜时间或补正文。旧数据缺元信息时使用同 ID 可见证据或中性来源描述。`QuestionReply.messageId` 对应实际答复，`Question.sourceMessageIds` 只证明关联；当前无独立原始提问标识时使用「相关证据」。点击仍需重新鉴权。
- `POST .../runs` 先返回 `RunCreated`，再订阅 SSE。用户级冲突时查询 active，复用本人 `sessionId/runId`。`tool_result.refs` 保留过程引用；事件卡只由[最终选集](#answer-items)驱动。
- `approval_required` 只给索引及脱敏摘要。未决详情经本人鉴权读取，过期或已决返回 409。新前端确认例：`{"arguments":{"eventId":2,"text":"核对复测结果","ownerId":null,"dueText":null,"sourceMessageIds":[803]}}`。以持久化工具名选择 `ApprovedQuestion` 或 `ApprovedTask`，拒绝未知字段、错分支、空白必填和非法日期；来源列表必传、允许空。旧客户端无 body 仅能确认合法完整原稿。
- 表单校验失败 400 保持待审批；越权 403/404 不泄露对象；同一批准内容重试返回原决定，异参返回 409 `CONFLICT`，反向、过期或取消后确认返回 409 `APPROVAL_ALREADY_DECIDED`。规范化可空字段、去除文本首尾空白、来源按去重 ID 集合比较。`ApprovalResult` 表示决定；最终写入结果以 `tool_result` 或运行详情为准。

## 3. SSE 事件契约

### 3.1 聊天 SSE（`GET /api/chat/stream`）

响应 `text/event-stream`；帧格式：

```
event: message.created
data: {"conversationId":4,"messageId":10086,"senderId":8,"sentAt":"2026-11-03T11:19:00+08:00"}
```

| event | payload | 说明 |
|---|---|---|
| `message.created` | `{ conversationId, messageId, senderId, sentAt }` | 新消息通知（仅同一会话在线成员收到；客户端按需用 REST 拉增量） |
| `conversation.updated` | `{ conversationId, lastMessageAt }` | 可选；会话列表排序/摘要刷新 |
| 心跳 | 注释帧 `: ping` | 每 15s；客户端保持连接 |
| 错误/关闭 | 服务端关闭连接 | 客户端指数退避重连 + 轮询兜底 |

聊天 SSE 不提供历史回放。ChatEvent 是前端组合后的 {type, payload}，type 取 event 行，payload 取 data 行；只推通知。重连先订阅再刷新会话列表，从每个已缓存会话最后连续拉取的消息 id 用 afterId 补齐，直到 hasMore=false。按 message.id 去重，不拿通知 id 直接推进游标。

### 3.2 Agent Run SSE（`GET /api/agent/runs/{runId}/stream?afterSeq=N`）

帧格式：`id: <seq>`、`event: <trace_type>`、`data: <AgentTraceEvent JSON>`；`AgentTraceEvent = { runId, seq, type, payload, createdAt }`；`afterSeq` 重放 `seq > N` 的持久化轨迹再接入实时流。

| type | payload（约定） | 说明 |
|---|---|---|
| `run_started` | `{ runId, sessionId }` | 运行开始 |
| `status` | `{ status, message?, progress? }` | 状态摘要（如准备中、调用模型、执行工具），不展示私有推理 |
| `text_delta` | `{ delta }` | 助手回答文本增量 |
| `text` | `{ text, messageId? }` | 可选完整分段/最终文本（如前端需要） |
| `tool_call` | `{ toolCallId, toolName, readOnly, argumentsSummary }` | Tool 调用开始（参数仅摘要） |
| `tool_result` | `{ toolCallId, toolName, status, resultSummary, refs?, coverage? }` | Tool 结果摘要（`refs` 可含消息/问题/任务编号） |
| `approval_required` | `{ approvalId, toolCallId, toolName, summary, expiresAt }` | 写入 Tool 等待用户确认；前端展示确认卡片 |
| `approval_decided` | `{ approvalId, decision, toolStatus }` | 用户确认/拒绝/超时后的状态 |
| `error` | `{ code, message, retryable }` | 可读错误；客户端可重试/提示 |
| `run_finished` | `{ status, messageId?, errorCode?, answerItems? }` | 终止事件；随后服务端关闭流 |

- **写入 Tool 审批流程**：`tool_call`（readOnly=false）→ `approval_required` → 前端调 `POST /api/agent/approvals/{approvalId}/confirm|reject` → 服务端恢复运行 → `approval_decided` → `tool_result` → 后续文本/完成。确认/取消的 REST 响应 `ApprovalResult` 同时返回，SSE 负责同步左栏/流程。
- `contextRefs`：发送 `[{type,id}]`，最多 20 项，按类型和内部 ID 去重。字段缺省继承、`[]` 清空、非空替换，显式 null 非法；新前端始终传全量。服务端校验 EVENT/QUESTION/CONVERSATION/MESSAGE 全集，拒绝不可见对象，不调用模型。
- 断开重连：前端重连时带 `afterSeq`（本 Run 最后连续处理的 `seq`，初始 0；按 runId + seq 去重，发现缺口重新拉取）；已结束运行重放后关闭；等待审批期间保持心跳，超时由 Run/审批 TTL 控制。

<a id="answer-items"></a>

#### 最终事件选集（FR-AGENT-12，#69 B1）

唯一传输位置为 `run_finished.payload.answerItems`；历史在 `AgentRunDetail.traceEvents` 读取同一终态。结构和双卡实例见 [OpenAPI](openapi.yaml) `RunFinishedPayload`、`AnswerItem`、`AnswerSource`。无新接口、工具、事件类型或库表。

| 结果 | 字段与消费规则 |
|---|---|
| 成功且有选卡 | `SUCCEEDED` + 有序非空数组。每项为 `event:{type:"EVENT",id,code}` 和至少一条 `sources:[{ref:ToolReference,label:string}]`。标签由服务端生成且只作纯文本；定位按 `ref.type/id` 重新鉴权。 |
| 已确认无选卡 | `SUCCEEDED` + `[]`，不请求概览。仅在查询完整且确无匹配时正文可以说没有匹配；不能以数组长度代替业务结论。 |
| 部分可用 | 仅保留通过验证的项，先通过 `status.message` 及正文说明范围/缺口。无法核验任何项时省略字段并提示，不补全或降级为 `[]`。 |
| 非事件回答、旧记录或未成功 | 缺省，禁止传 null。保留允许查看的正文、原时间与可验证的过程引用；失败、取消和超时按实际终态展示。遇到不合法扩展不得重试写操作、卡住运行或展示整批候选。 |

服务端按事件主键首次出现保序，同事件合并有效来源（`type,id` 去重）；只展示选中来源，折叠列表跨卡去重。前端分批请求 `GET /api/workbench/events/overviews`（每批 ≤20），按事件主键映射回选中顺序，禁止使用返回顺序、逐卡查详情或从 Markdown 识别对象。概览缺项立即清对应旧数据；加载失败可独立重试，正文不丢失。

实时、重连、刷新、历史详情均校验 Run 归属、当前身份、可见性及来源归属。撤权删除对应引用和标签，来源全部失效时删除该项；全被裁剪则省略选集并提示不可用。正文、工具摘要或增量无法安全分离时整体隐藏受影响内容，保持事件序号连续，不回退缓存。旧记录不重新调用模型。

**发布顺序**：0.3 前端对终态做字段白名单校验。先发布兼容缺省、空和非空的前端（含实时与历史解析、旧运行测试），确认旧页面已退出或刷新后，再启用服务端输出；混用时保持旧输出。回滚先停新输出，历史读取端保留兼容，禁止把旧解析器直接指向已写入新结构的历史。

---

### 3.3 摘要进度与回放

沿用十种 Run 事件。`status.progress` 按 toolCallId 发送累计值，例：`{"toolCallId":42,"phase":"MAP","readCount":1500,"processedCount":900,"totalCount":1500,"completedBatches":9,"totalBatches":15}`。用新 seq 替换旧值，重放不累加。批次按模型输入预算计算，与分页数独立。

`tool_result.coverage` 返回范围、状态、读取数、完成数及已知总数。日期窗为带偏移的 `[fromInclusive,toExclusive)`；指定消息仅统计指定集合。`COMPLETE` 要求非空、全文分批和归并全部成功；`EMPTY` 总量为零；`PARTIAL` 明示原因及已处理范围。取消、超时、权限失效时以 Run 终态为准，已撤权内容不再回放。进度和 trace 不含整批正文、私有推理或完整表单。

## 4. 权限与可见性规则（接口层）

| 场景 | 规则 |
|---|---|
| 会话/消息读取 | 仅 `ACTIVE` 且为会话成员的当前用户；非成员统一 403/404（不返回是否存在） |
| 消息发送 | 成员 + 账号 `ACTIVE`；引用消息同会话；被 @ 用户为活跃成员；正文 1~2000 字 |
| 工作台列表/详情 | 仅业务用户（非 ADMIN）；事件/证据/问题/任务按当前用户可读消息裁剪；未可见返回 404；`mine/other/all` 按 related 字段与可见集合过滤 |
| 工作台回复（`POST /api/workbench/replies`） | 目标会话必须为当前用户可写的已有会话（不自动建群）；`citedMessageIds` 必须属于目标会话且可读；`questionId` 必须可见且属于该事件/当前用户可见；发送成功问题置 `REPLIED`；这是唯一能绑定问题并推进问题状态的接口（core 发消息接口无 `questionId`） |
| 个人待办 | 仅任务负责人本人且任务未完成；仅本人可见/可改；不改变任务状态 |
| Agent 业务接口 | 仅业务角色（非 ADMIN）；会话/运行/审批仅本人可访问；Tool 实际执行受服务端权限约束；写入 Tool 必须审批 |
| 管理接口 | 仅 ADMIN；管理员不能读业务消息正文/代发；用户/技能/模型/审计操作均写审计 |
| 读接口外的写接口 | 无直接创建事件/问题/任务的普通接口（P0 仅 Agent 写入 Tool 创建问题/任务；事件数据由样例/后续导入） |

---

## 5. 与数据库/领域模型对应关系（摘要）

- `UserProfile/UserSummary` ↔ `iam_user + iam_department`；`Role/AccountStatus` 同枚举。
- `ConversationSummary/Detail`、`Message`、`MessageContext` ↔ `chat_conversation/chat_conversation_member/chat_message/chat_message_mention`；`hasMention` 由近 30 条可见消息 mention 计算（A-08）。
- `WorkbenchEventSummary/WorkbenchDetail` 不作为表存储，由 `wb_*` + 可读消息聚合计算；`EventEvidence/Question/QuestionReply/Task/PersonalTodo` 字段对应 `wb_event_evidence/wb_question_thread/wb_question_reply/wb_task/wb_personal_todo`。
- `AgentSession/Message/RunDetail/TraceEvent` ↔ `agent_session/agent_message/agent_run/agent_trace_event/agent_tool_call/agent_tool_approval`；`AgentTraceEvent.seq` 对应 `agent_trace_event.seq`。
- `Skill/ModelConfigView` ↔ `agent_skill/agent_model_config`；`Skill.allowedTools` 限制在 6 个 P0 Tool；`ModelConfigView` 永不包含 `apiKey` 明文。
- `AuditLogItem` ↔ `audit_log`（`detail` 为脱敏 JSON）；`targetType` 为 `USER/CONVERSATION/MESSAGE/QUESTION/TASK/SKILL/MODEL_CONFIG` 等类型，`targetId` 为**内部数字主键**（`BIGINT`，可空、多态不建外键），`targetCode` 为**业务编号/名称**（如 `U011`、`Q-101`、`MA000001`、`TASK-001`、`SK-1`、`default`；两者都无目标时可为空/空串）。

---

## 6. 契约维护

- OpenAPI 是 HTTP 和事件字段的唯一来源。每个 operationId 唯一且稳定。按 [并行开发指南](parallel-development.md) 更新类型与测试。
- 工作台路径、列表和详情使用 `event/question`；Agent 输入引用使用 `EVENT/QUESTION/CONVERSATION/MESSAGE` 和数字 ID，输出另含 TASK，业务编号仅展示。普通聊天不反查工作台关系，答复关联看 WorkbenchReplyResult.question 和 Question.replies。独立问题不依赖父事件。
- 审计筛选和写入共用 OpenAPI 的 AuditAction、AuditTarget，CI 与 core.api 同名枚举核对。QUESTION_RESOLVED 兼容样例。AGENT_RUN_FINISHED 通过 result 区分成功与失败。动作中文映射见 UI 设计。
- P0 不提供重命名会话；skillId 可选，服务端校验启用状态和工具白名单。
- **API-05**：登录失败错误提示/锁定阈值（技术方案建议 Redis 5 次/分钟）需在安全实现阶段固定；OpenAPI 已预留 429。
