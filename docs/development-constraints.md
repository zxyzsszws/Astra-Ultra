# Astra 开发约束文档 · Iter 3

| 项目 | 内容 |
|---|---|
| 版本 | Iter 3（已确认的目标，交付进度见验收门禁） |
| 日期 | 2027-01-01 |
| 状态 | 生效（开发前约束） |
| 依据 | `docs/requirements.md`、`docs/domain-model.md`、`docs/ui-design.md`、`docs/database-design.md`、`docs/technical-design.md`、`docs/openapi.yaml`、`docs/api-design.md` |
| 配套 | `docs/acceptance-gates.md`（验收门禁与检查表） |

> 本文件把前 6 步的决策固化为开发约束。**技术方案 §11 的 TD-01～TD-10 默认决策视为已批准基线**；与 `AGENTS.md`、需求文档冲突时，先停下更新文档并评审，不允许在代码里私自选择。双栏静态稿的使用边界见 [图号索引](prototype-inventory.md)。

---

## 1. 生效决策基线

| 项 | 生效约束 |
|---|---|
| 后端 | Java 17 + Spring Boot 3.3.x（当前骨架 3.3.5）+ Maven 多模块；MyBatis-Plus 3.5.x；不用 JPA / Spring Cloud / Lombok（未批准依赖不得引入） |
| 数据库/缓存 | MySQL 8.0.16+（库 `astra`，表前缀归属模块）；Redis 7（幂等加速、限流、后续多实例 Pub/Sub）；Flyway 管理迁移 |
| 前端 | Vue 3 + TypeScript + Vite + Pinia + Vue Router；Element Plus 按需；Axios；`@microsoft/fetch-event-source`；`markdown-it` + `DOMPurify` |
| 实时/流式 | 统一 **REST 写入 + SSE 推送**（聊天通知 `/api/chat/stream`、Agent `/api/agent/runs/{runId}/stream`）；不引入 WebSocket |
| Agent | 单一通用 Agent + 常驻左栏；自研轻量 Harness；P0 仅 6 个 Tool（4 只读 + 2 写入需本人审批）；OpenAI 兼容协议，`base_url/model/api_key` 服务端保存脱敏 |
| 模块边界 | `app → agent/workbench/core`、`agent → workbench/core`、`workbench → core`、`core → common`；禁止反向/循环/跨模块 Mapper |
| 范围 | 按 `requirements.md` §1.3：P0 包含登录/JWT、消息、通讯录、工作台、左栏 Agent与 Tool、系统管理 4 项；P1 后置 |
| 协议/模型 | 以 `docs/openapi.yaml` 为接口唯一契约；字段/路径/SSE 事件名不得私自偏离 |

---

## 2. 职责与协作边界

| 角色 | 负责范围 | 评审/合并职责 |
|---|---|---|
| 前端负责人 | `frontend/`：页面/组件/状态/REST/SSE 客户端、设计还原、前端测试 | 前端 PR 自检；接口变更需与后端共同确认 OpenAPI |
| 后端基础聊天业务 | `astra-core`（identity/chat/audit）、负责 `astra-common` 和 app 安全与异常的技术方案 | core PR 自检；对其他模块公开接口变更需通知 workbench/agent |
| 后端工作台业务 | `astra-workbench`（event/question/task/todo/query/reply） | workbench PR 自检 |
| 后端 Agent 业务 | `astra-agent`（runtime/tool/skill/model/session/approval/web） | agent PR 自检；Tool 契约变更需同步领域模型/测试/文档 |
| 验收与合并 | `astra-app` 装配与配置（与后端共维）、契约/E2E/安全/边界门禁、合并把关 | 每 PR 检查门禁；组织跨模块联调与发布验收 |

公共文件维护人和首轮任务见 [并行开发指南](parallel-development.md)。

**跨模块/公共改动规则**：

- 修改 `astra-common`、`astra-app` 安全/配置、根 `pom.xml` 依赖版本、`docs/openapi.yaml`、`database/` 迁移：必须记录原因、影响范围与验证结果。
- 任何模块负责人不得直接改其他模块业务代码；需要对方提供接口/修正时，通过 PR 评论/issue 协作或在公共接口文档中约定后由归属负责人修改。
- 文档负责人：每个模块 owner 同步维护对应文档章节；验收角色维护总进度与门禁记录。

---

## 3. 模块与架构约束（强制）

### 3.1 Maven 模块与依赖

- 必须保持 `backend/` 五模块：`astra-common`、`astra-core`、`astra-workbench`、`astra-agent`、`astra-app`；不得合并/新增模块，除非先更新 `domain-model.md` 与 `technical-design.md`。
- 允许依赖（编译期）严格为：
  - `astra-core → astra-common`
  - `astra-workbench → astra-core, astra-common`
  - `astra-agent → astra-core, astra-workbench, astra-common`
  - `astra-app → 全部`
  - `astra-common → 无业务模块`
- 禁止循环依赖、禁止 `core` 依赖 `workbench/agent`、禁止 `workbench` 依赖 `agent`、禁止任何模块依赖 `app`。
- 必须用 **ArchUnit** 测试固化（M0 建立，CI `mvn verify` 强制执行）：
  1. 模块依赖方向与上表一致；
  2. 禁止跨模块引用 `..mapper..`、`..entity..` 包/类；
  3. 禁止 Controller 直接依赖 Mapper；
  4. 禁止 `astra-agent`/`astra-workbench` 等跨模块直接使用对方 Mapper；
  5. 公共 `api` 包/服务接口以外的内部类不应被跨模块引用（按包规则、命名 `..internal..` 或 ArchUnit 白名单）。

### 3.2 包与分层

- 模块内按领域分包（沿用骨架包名）；每包补齐 `package-info.java` 说明职责；业务实现按 Controller / Service / Mapper / Entity / DTO 分层。
- **Controller**：路由、参数校验（`@Valid`）、`@PreAuthorize` 角色限制、DTO 转换；不写业务逻辑、不直接访问 Mapper、不返回 Entity。
- **Service/AppService**：用例编排、事务（`@Transactional(rollbackFor = Exception.class)`）、从 `CurrentUser` 取身份、领域规则、审计调用；跨模块调用只调对方公开接口。
- **Mapper**：只访问本模块表；复杂 SQL 用 XML/Wrapper；禁止拼接字符串 SQL；禁止跨模块 join 对方表（跨模块数据用公开服务/DTO 组合；确需性能优化先评审）。
- **Entity/DTO**：Entity 只在模块内持久层使用；跨模块与对前端统一 DTO（`api`/`dto` 包），不得暴露持久化对象。
- **通用响应/错误**：使用 `astra-common` 的 `ApiResponse`/`PageResult`/`ErrorCode`/`BusinessException`（M0 实现）；禁止自定义散落格式；`astra-app` 全局异常处理统一映射。

### 3.3 数据归属

- 表前缀归属（`database-design.md`）：`iam_* / chat_* / audit_*` → core；`wb_*` → workbench；`agent_*` → agent；不得越界读写。
- 同一数据库实例、跨模块物理外键只保证完整性；应用层不得据此做跨模块级联业务操作或直接查询对方表。
- `audit_log` 只追加：禁止 UPDATE/DELETE；业务审计通过 `AuditService` 写入。
- 事务边界在发起用例模块；跨模块协作（如工作台回复）在同一事务内通过公开服务完成；事务提交后再做 SSE 推送/外部副作用。

---

## 4. Git 与协作流程

1. **主分支保护**：`main` 只接受 PR 合并。所有 PR 的必需批准数为 0，合并条件按 `acceptance-gates.md` §6.2 执行。
2. **分支命名与归属**：四个长期模块开发分支 `dev/frontend`、`dev/core`、`dev/workbench`、`dev/agent`（已创建）；功能模块 agent 只能在自己的 `dev/<module>` 分支开发/提交，PR 固定 `dev/<module> → main`，禁止直接改 `main` 或其他模块分支。经验收负责人同意的短期子分支用 `feat/<module>-<简述>` / `fix/<module>-<简述>`，必须从对应 `dev/<module>` 切出、只能合回对应 `dev/<module>`，不得直接向 `main` 提 PR。验收负责人非合并改动使用 `chore/acceptance-<简述>` 分支并走 PR；用户指令的文档/临时任务按用户指定分支。
3. **提交信息**：采用 Conventional Commits，例如 `feat(core): message send idempotency`、`fix(workbench): reply marks question replied`、`docs(api): ...`、`test(agent): approval timeout`；一次提交聚焦一个主题，避免把格式化与业务改动混在一起。
4. **PR 描述必须包含**：变更目的、关联 `FR-*/BR-*/UC-*`/Issue、涉及模块、变更文件/迁移/契约、验证命令与结果（含失败说明）、风险/回滚、截图（前端改动）。
5. **视觉参考只读**：功能 PR 不得包含 `prototype/**` 变更。仅在用户明确授权替换底稿时，由验收负责人单独提交底稿和配套文档，在 PR 中说明授权、来源及校验结果。不得将 HTML/CSS/JS 复制到正式代码。
6. **禁止提交**：`node_modules/`、`frontend/dist/`、`backend/**/target/`、`.env`、真实密钥/密码/API Key、日志、IDE 配置、本地数据库文件、临时截图/工具输出（`.gitignore` 已覆盖，发现误提交需立即移除并轮换密钥）。
7. **合并方式**：所有 PR 合入 `main` 使用 **Create a merge commit**（GitHub Merge pull request），保留 PR 头提交和分支汇合历史；不使用 Squash and merge / Rebase and merge。合并前分支必须包含最新 `main`、三项 CI 全绿且无未解决讨论；禁止跳过门禁强制合并（例外流程见 `acceptance-gates.md`）。合并到 `main` 只能由验收/合并负责人执行（用户明确要求除外），模块 agent 不得自行合并。
8. **并发冲突**：跨模块接口/公共 DTO 变更先合并契约（`docs/openapi.yaml` + 公共接口 PR）再由各模块跟进；文件冲突由对应 owner 协商解决，不直接覆盖他人改动。
9. **GitHub/MCP 协作**：MCP 配置/API Key、模块分支 `dev/<module>`、PR、`[CR]` 变更请求 Issue、第 N 轮 `[ITER n][module]` 迭代任务 Issue、验收/合并负责人评估与合并 main 的规则见 `docs/github-mcp-workflow.md`；功能模块不得直接改 `main` 或其他分支、不得自行合并 PR；越界/新需求先提 Issue，不得先写代码。当前无模块负责人独立 GitHub 账号映射，使用共享账号 `zxyzsszws` + 标签/用户转发，不使用 Copilot coding agent。

---

## 5. 后端编码约束

- **依赖白名单**：仅使用 `backend/pom.xml` 已批准的 Spring Boot starters（web/validation/security/data-redis/actuator）、MyBatis-Plus、MySQL 驱动、JJWT、Springdoc、Flyway、WebClient（仅 `astra-agent` LLM 客户端）、测试库（JUnit/AssertJ/Mockito/MockMvc/Testcontainers/ArchUnit）。新增任何依赖需先更新 `docs/technical-design.md` 并经评审；禁止引入 Lombok、MapStruct、Spring Cloud 等未批准依赖（需要时先评审）。
- **Java 风格**：Java 17；4 空格缩进；包名小写；类/方法 Pascal/camel；常量 UPPER_SNAKE；DTO 用 `record` 或不可变类（团队统一）；禁止 `System.out`/`printStackTrace`，统一 SLF4J；异常用 `BusinessException(ErrorCode)`，不吞异常；不返回 `null` 集合（返回空集合）。
- **身份与权限**：所有业务 Service 从 `SecurityContext`/`CurrentUser` 取身份，禁止信任请求体/参数里的 userId/role 做授权；会话成员、工作台可见性、管理员隔离必须服务端校验；管理员接口加 `@PreAuthorize("hasRole('ADMIN')")` 且不得返回业务消息正文/代发。
- **状态与规则**：问题/任务/Agent 状态变更只能通过领域服务方法并校验当前状态；禁止在 Controller 或 SQL 中直接跨状态更新；问题答复必须走「发送消息 + 写入 `wb_question_reply` + 问题置 `REPLIED`」事务（BR-14）；业务编号（`account/code/...`）由服务端生成，前端不可指定。
- **幂等**：消息发送按 BR-13 实现（Redis 快速判定 + `chat_message_dedupe` 唯一键兜底）；审批按审批单幂等；重复请求返回同一结果，不重复业务副作用/审计风暴。
- **审计**：所有关键写操作通过 `AuditService` 记录（登录失败/账号状态/角色、Skill/模型配置、消息发送、工作台回复、问题/任务创建、Agent 写入审批/执行、Token/权限拒绝关键场景等）；`summary/detail` 不得包含完整消息正文、密码、API Key、Prompt 原文、模型私有推理。
- **参数/边界**：Bean Validation 全量校验；长度/分页上限按 OpenAPI（消息 ≤2000、Agent 输入 ≤500、个人待办 ≤80、pageSize ≤100）；外部输入不得直接拼入 SQL/LIKE/排序字段（排序字段白名单）。
- **时间/时区**：统一 `Asia/Shanghai`；数据库 `DATETIME(3)`；接口时间格式按 `api-design.md`（与步骤 5 确认一致）；不使用原型 `asOf` 时点语义。
- **日志**：SLF4J 参数化日志；MDC 带 `requestId`（必要时 `userId`/`runId`）；禁止打印正文/密钥/token/密码；生产 INFO 级别，DEBUG 仅限开发且不得打印敏感数据；异常记录堆栈但对外只返回可读信息。
- **核心模块专属**：
  - `astra-core`：`CurrentUserProvider`/`ConversationQuery`/`MessageQuery`/`MessageCommand`/`UserDirectoryQuery`/`AuditService` 等公开接口稳定、文档化；`chat_message` 写入后的 SSE 事件在事务提交后发布；消息 code 生成规则在实现文档说明（≤32 字符，唯一）。
  - `astra-workbench`：可见性裁剪只能在服务端读模型完成（按当前用户可读消息集合过滤证据/摘要/来源）；查询不得向无权用户泄露摘要；虚构/演示逻辑禁止进入领域服务。
  - `astra-agent`：Tool Handler 只能调用 core/workbench 公开接口；写入 Tool 参数在审批确认时使用完整最终参数，保存 `approved_arguments` 并二次校验；Run 线程池、取消、超时、重连回放必须按技术方案 §4/§5 实现；SSE 事件类型与 payload 严格遵循 `api-design.md` §3.2。
- **禁止**：在正式代码中读取 `prototype/` 文件、复制原型 JS 规则引擎、使用 `localStorage` 作为业务数据持久化、按前端传入 `asOf`/模拟状态做判断、单机模拟身份/角色切换。

---

## 6. API 契约约束

1. **契约先行**：任何接口新增/变更先改 `docs/openapi.yaml`（必要时同步 `docs/api-design.md`），经评审后前后端再实现；合并时 PR 必须包含契约与实现一致。
2. **路径与版本**：统一 `/api` 前缀；P0 无 URL 版本号；破坏性变更需评审并同步前端/契约（必要时新增版本路径或字段兼容）。
3. **响应约定**：同步接口统一 `ApiResponse` 包裹 `{code,message,requestId,data}`；错误用 HTTP 状态 + `ApiError`；错误码集中在 `ErrorCode` 枚举并同步更新 `api-design.md`；禁止返回堆栈。
4. **分页/游标**：列表 `page/pageSize`（上限 100）；消息列表用 `beforeId/afterId/limit` 游标；新增列表默认分页，禁止无上限返回全量。
5. **幂等**：`POST /api/conversations/{id}/messages`、`POST /api/workbench/replies` 支持可选 `X-Idempotency-Key` 并实现 BR-13；审批接口幂等；重复请求不改变语义。
6. **SSE 契约**：
   - `GET /api/chat/stream`、`GET /api/agent/runs/{runId}/stream?afterSeq=N` 使用 `text/event-stream`；
   - Agent 事件 `event` 仅用约定 10 类（`run_started/status/text_delta/text/tool_call/tool_result/approval_required/approval_decided/error/run_finished`），`id=seq`，payload 不含私有推理/密钥/越权内容；
   - 禁止通过 SSE 上行提交用户操作（审批/发送仍走 REST）。
7. **权限**：接口路径/示例不得暗示可传 userId/actorId 越权；`contextRefs` 由服务端校验；管理员接口与业务接口分离；未授权统一 403/404 语义。
8. **契约测试**：M0/M4 接入 Springdoc 与 OpenAPI 契约校验；实现阶段的运行时接口与 `docs/openapi.yaml` 差异必须修复或先更新契约；`operationId`/字段命名保持稳定（前端类型/测试依赖）。
9. **OpenAPI 变更流程**：修改字段/必填/枚举/路径/错误码 → 更新 `openapi.yaml` + `api-design.md` → 通知前端与相关模块 owner → 双方实现/测试 → 验收检查契约 diff。

---

## 7. 数据库与迁移约束

- **只允许 Flyway 变更**：正式工程 schema 由 `backend/astra-app/src/main/resources/db/migration/V{n}__{description}.sql` 管理；禁止在环境上手改表结构；每次迁移必须能在空白 MySQL 8.0.16+ 上从 V1 顺序执行成功。
- **基线转换**：M0 将 `database/01_schema.sql` 转为 `V1__baseline.sql`（去掉 `CREATE DATABASE`、`USE`、`DROP TABLE` 等 dev 脚本语句）；V2 已用于发送防重，后续变更新增未使用版本；不得直接改已执行过的迁移文件（除尚未发布的开发分支基线，评审确认）。
- **设计同步**：任何表/列/索引/约束变更必须同步更新 `docs/database-design.md`、必要时更新 `database/01_schema.sql` 与样例 SQL；文档与迁移不一致不得合并。
- **命名/规范**：表前缀严格归模块；字段 snake_case；主键 `BIGINT UNSIGNED AUTO_INCREMENT`；业务编号列唯一（`account/code/...`）；时间 `DATETIME(3)`；字符集 `utf8mb4`；外键命名/删除行为按 `database-design.md`；新增外键/唯一键需说明业务目的。
- **数据安全**：`password_hash` 只存 BCrypt；`api_key_encrypted` 只存 AES-256-GCM 密文；审计/日志不存完整正文、密码、Key、Prompt 原文；测试样例密码/Key 仅限开发样例，生产不得沿用。
- **样例数据**：`database/02_seed_sample.sql` 仅开发/测试环境；不进入生产 Flyway 迁移；新增样例数据需在 `database-design.md` §7 记录来源/转换口径/数量；禁止用 `prototype/` 运行时文件直接导入。
- **P0 状态约束**：问题 7 态/任务 3 态枚举与数据库一致；P0 只实现创建/指派/答复（问题）与创建/指派/完成（任务）流转，不得私自增加正式答复/会商群/工单/撤回/已读字段或表。
- **只追加/禁删**：`audit_log` 无 UPDATE/DELETE 业务接口；P0 不提供消息/会话/用户删除 API；`audit_log` 保留期与归档策略按技术方案（≥180 天）实现/运维。

---

## 8. 前端编码约束

### 8.1 全前端原型一致性（强制）

1. 登录、业务、管理、错误页、弹层、表单、通用组件、响应式和所有用户可见变更均受约束。先读[图号索引](prototype-inventory.md)，任务逐项绑定已确认的图号、状态、需求、适配范围和 token。旧页面、截图、组件库默认样式、历史 Figma 和待复核图不能授权开发。
2. 逐项还原布局、比例、宽度、间距、对齐、文字层级、颜色、边框、圆角、阴影、图标、文案、入口、数据顺序、状态和交互。不得自行增减按钮、标签、背景、箭头、分区、提示或操作步骤。公共样式改动列出所有受影响页面。
3. 缺画面、缺状态、待复核或规则冲突时，停止受影响部分，向验收负责人提交 `[CR]`，附场景、图号、差异、需求及影响。验收协调补图，用户确认后单独更新底稿、索引、UI 和 token；批准基线合入再实施。不得先做近似版本再补审。
4. 逻辑改动先补测试。按[视觉门禁](acceptance-gates.md#visual-gate)保留同尺寸证据及实页计算样式，验收负责人分别判定功能与视觉。拒绝用当前实现反向更新基准以消除差异。

### 8.2 工程规则

- **语言/结构**：Vue 3 `<script setup lang="ts">` + Composition API；`strict: true`；避免 `any`（确需时注释原因）；按 `frontend/README.md` 目录分层：`api/`、`sse/`、`stores/`、`router/`、`components/`、`features/`、`styles/`、`utils/`、`views/`。
- **数据访问**：所有 REST 调用集中在 `src/api`（Axios 实例 + 拦截器）；SSE 封装集中在 `src/sse`（`fetch-event-source`，Authorization header、`afterSeq` 重连、事件分发）；组件/store 不直接散落 axios/fetch/EventSource；禁止 `localStorage` 存业务数据（仅可存 JWT/非敏感 UI 偏好，按安全约定）。
- **状态**：Pinia stores 按 auth/chat/workbench/agent/admin 等域划分；服务端数据不长期复制到多个 store（避免不一致）；SSE 事件到达后通过 API 拉取/更新对应 store。
- **权限仅展示**：路由守卫/按钮显隐只提升体验，不替代后端鉴权；收到 403/404 按统一错误处理（无权限页/提示）；前端不得自行拼接“可见范围”数据。
- **设计系统**：颜色/字号/间距/圆角/阴影必须使用 `src/styles/tokens.css` 中的 CSS Variables（由 `docs/design-tokens.json` 落地），禁止硬编码设计色值/尺寸（除布局一次性值需经设计确认）；Element Plus 仅作为基础控件并按 token 覆盖主题；业务组件优先按 `docs/ui-design.md` §5 实现；新增/修改 token 先更新 `design-tokens.json` 与 `ui-design.md`。
- **页面与状态**：P0 页面必须实现 `ui-design.md` §4 的空/加载/错误/只读/无权限状态与文案；禁止出现“模拟/本地规则/时点/工单/演示”等原型词；所有 P0 页面需在 1440 基准与 ≥1024 适配；P1 页面仅占位，不提前实现大范围看板/回顾。
- **安全渲染**：禁止未清洗 `v-html`；Agent Markdown 经 `DOMPurify` 白名单清洗后渲染；用户输入/消息内容按文本插值；外部链接安全属性；不在前端打印/存储 API Key。
- **回答与答复**：事件卡仅消费[最终选集](api-design.md#answer-items)，禁止从工具候选、正文、历史缓存自动补卡。事件详情只在问题下答复；筛选与编辑对象分离。不得全局取消焦点，复合编辑器只在外层提供焦点反馈。
- **Agent/SSE 交互**：显式选择的对象 以结构化 `contextRefs` 随 run 请求发送，同时展示 chip；执行过程时间线按事件渲染；写入 Tool 确认卡只在 `approval_required` 展示，确认/取消走 REST；运行中禁用输入/审批等待状态按 `ui-design.md` §4 AG-05/AG-06 实现；断线重连带 `afterSeq`；不展示私有推理。
- **禁止**：复制 `prototype/` HTML/CSS/JS；引入未批准依赖（Element Plus/Pinia/Axios/markdown-it/DOMPurify/fetch-event-source/测试库以外需先评审）；在前端写业务规则/权限判断/状态机；自行修改契约字段名。
- **前端工具链**：M0 需补齐 ESLint（`eslint-plugin-vue`、`@typescript-eslint`）与脚本 `lint`；当前 `package.json` 的 `typecheck`/`build`/`test:unit` 必须持续通过；Playwright E2E 在 M0/M4 配置（见验收门禁）。

---

## 9. Agent / Tool / Harness 约束

1. **单 Agent 原则**：只实现一个运行时与常驻左栏；禁止为工作台/消息/看板等场景新增独立 AI 服务、独立 Prompt 端点或独立助手页面；场景差异仅通过 `contextRefs` + Skill `prompt_template` + `allowedTools` 实现。
2. **Tool 集合**：P0 仅允许 `query_workbench`、 `analyze_event`、`summarize_conversation`、`draft_reply`（只读）、`create_question`、`create_task`（写入需审批）；新增 Tool 必须先更新 `domain-model.md`、`requirements.md`、OpenAPI/测试与评审，禁止运行时动态注册未评审 Tool。
3. **白名单与 schema**：模型返回的 tool 必须同时满足「在有效白名单内（无 Skill 为六工具，指定时仅取启用 Skill.allowedTools）」+「已注册 Tool」+「参数符合只读或提案 JSON Schema」；校验失败写入 ToolCall/错误 trace 并回传模型，不执行、不抛 500；`allowedTools` 子集校验在 Skill 保存时进行。
4. **权限与上下文**：Tool Handler 强制接收服务端 `CurrentUser` 并从数据库/服务校验可见性；禁止信任模型生成的 userId/role/actorId；`analyze_event`/`summarize_conversation` 等只返回当前用户可见数据；`draft_reply` 不发送；模型无数据库/网络/文件访问能力。
5. **写入审批**：`approval_required` 挂起，提案可缺必填值，仅本人可补齐、修改并确认。事务校验并保存最终参数和决定，执行时重新校验并仅执行批准版本。审批 TTL 10 分钟，修改不续期。取消或过期不写入；决策和结果脱敏审计，SSE 推送 `approval_decided`/`tool_result`/`error`。
6. **Harness 可靠性**：同一用户跨会话同时仅一个活跃 Run；最大步数默认 16、普通/长摘要累计预算 120/900s（审批等待独立计时）；由有界线程池执行；取消/超时/断线不能留下 RUNNING 僵尸 Run；SSE 先落库 `agent_trace_event` 再推送；重连带 `afterSeq` 可完整重放；不把私有推理/敏感 Prompt 写入 trace。
7. **模型配置**：`agent_model_config` 单例；`api_key_encrypted` 使用 env 主密钥 AES-256-GCM 加密解密；接口只返回 `apiKeyMasked`/`hasApiKey`；连通性测试真实调用、不记录 Key；不做旧检索参数（topK/权重等）、不做全局系统 Prompt 配置页；基础 system prompt 为应用常量，场景提示词在 Skill 模板。
8. **测试约束**：Agent 相关 PR 必须包含 Stub `LlmClient` 测试（正常文本/工具调用/审批确认/审批拒绝/超时/取消/非法工具/越权/重连回放）；CI 禁止依赖真实 LLM；真实模型仅手动联调（`.env` 配置，不入库）。

---

## 10. 安全与配置约束

- **密钥管理**：`ASTRA_JWT_SECRET`、`ASTRA_LLM_KEY_SECRET`、数据库/Redis 密码、真实模型 API Key 只存在环境变量/本地未提交 `.env`；仓库只提交 `.env.example` 占位；日志/异常/响应/审计不得出现密钥/密码/token。
- **认证**：JWT 必须校验签名、过期、`sub` 对应用户存在且 `ACTIVE`；角色以数据库当前值为准；登录限流与失败审计按技术方案；密码 BCrypt（cost≥10）。
- **授权**：管理员接口仅 ADMIN；管理员不能读消息正文/代发/进业务会话工作台；业务数据必须按会话成员关系/可见消息过滤；所有 403/404 不泄露资源存在性细节。
- **输入/输出**：Bean Validation + 长度/枚举/格式校验；MyBatis 参数绑定；Vue 转义 + DOMPurify；禁止在日志/错误响应打印请求敏感体；SSE 事件 payload 只包含前端展示所需字段。
- **CORS/HTTP 安全**：CORS 白名单仅配置项；生产由 Nginx 同源；安全响应头按技术方案；Actuator 仅暴露 health 且不对公网。
- **依赖与漏洞**：不得引入未评审依赖；关注依赖版本安全更新（Spring Boot BOM / package-lock 锁定）；发现安全漏洞先记录并按门禁处理。
- **Prompt/Agent 安全**：系统提示与 Skill 模板不得包含密钥/敏感数据；外部用户输入不能突破 Tool 白名单/服务端权限；模型输出不直接作为 HTML/命令/SQL 执行；审批只能在弹窗由用户本人触发。

---

## 11. 测试与质量约束

| 类型 | 强制要求 |
|---|---|
| 后端单元测试 | 每个新增/修改领域规则、权限校验、幂等、状态机、审批流程必须有 JUnit 5 测试；纯逻辑优先单测（Mock 外部依赖） |
| 架构测试 | `astra-app` 中必须包含 ArchUnit 测试（依赖方向/跨模块 Mapper/Controller 规则），违规即失败 |
| 集成测试 | Repository/事务/唯一约束/安全过滤器/关键 API 使用 Testcontainers MySQL 8 + Redis；不得只依赖 H2 或本地库；无 Docker 环境本地可跳过但 CI 必须运行并通过 |
| 契约测试 | PR 涉及 API 时运行 OpenAPI 校验/MockMvc 契约测试；`docs/openapi.yaml` 校验必须通过（YAML 解析 + `$ref` 检查） |
| 前端单元/组件 | 关键 stores、SSE 解析与重连、ApprovalCard/TraceTimeline/表单/权限错误态必须有 Vitest 测试；改 UI 需更新/新增相关组件测试 |
| E2E | 每个 Gate 必须跑对应 P0 流程的 Playwright 用例（见 `acceptance-gates.md`）；登录/消息/工作台回复/Agent 审批确认与取消/管理员配置为核心必跑 |
| Agent LLM | Stub `LlmClient` 覆盖所有 Harness 分支；真实 LLM 不进入 CI；手动联调记录结果（可选截图/文本） |
| 覆盖率（建议门槛，M4 验收） | 后端业务模块（core/workbench/agent）新增/修改代码行覆盖率 ≥80%，模块整体行覆盖 ≥70%（JaCoCo 统计，排除 DTO/配置/生成代码）；前端不强制百分比但 P0 关键组件/核心逻辑需有测试；不得通过删除/跳过测试“达标” |
| 测试纪律 | 禁止提交 `@Disabled`/`skip` 无原因测试；测试必须可重复、不依赖执行顺序/网络/真实时间（使用固定时钟/测试配置）；E2E 用例之间重置状态或独立数据 |

- 所有测试命令/脚本在 M0 配置完成并写入 `AGENTS.md`/README；新增/修改测试必须能在 CI 和本地按文档命令运行。
- 修 bug 时先补回归测试再修复；安全/权限/幂等/数据迁移缺陷必须补自动化测试。

---

## 12. 文档、契约与可追踪性

1. **唯一事实来源**：`docs/requirements.md`（需求）、`docs/domain-model.md`（领域/边界）、`docs/database-design.md`（库表）、`docs/openapi.yaml` + `docs/api-design.md`（接口）、`docs/ui-design.md` + `docs/design-tokens.json`（UI）、`docs/technical-design.md`（技术）、`docs/development-constraints.md` + `docs/acceptance-gates.md`（约束/验收）；`prototype/` 不是需求或代码来源。
2. **需求追踪**：每个 PR/提交说明必须写关联 `FR-*/BR-*/UC-*`；新增/调整行为先更新需求文档并评审；不允许“代码先做、文档后补”的无记录变体。
3. **文档同步时机**：接口变更→OpenAPI+api-design；表结构→database-design + 迁移 + 样例说明；UI 规范/token→ui-design/design-tokens；模块/技术选型→domain/technical；每次同步在 PR 中列出。
4. **假设与未决项**：未决事项记录在对应文档的待评审表（domain D-*、ui A-*、技术 TD-*、API-*、DB-*）；采用默认假设时在实现/PR 中注明，确认后先更新文档。
5. **视觉参考**：全前端仅参照[静态稿](../prototype/双栏界面静态稿.html)，按[索引](prototype-inventory.md)区分阶段和确认状态。禁止回查旧原型作为实现依据，禁止引入静态稿依赖。
6. **文档格式**：中文 UTF-8；表格/结构化列表；链接使用仓库相对路径；避免过时截图/命令；新增文件同步更新 `AGENTS.md` 目录树与进度。

---

## 13. 明确禁止清单（速查）

- ❌ 未经用户明确授权变更 `prototype/**`，或在正式代码 import/读取/复制 `prototype/` 文件/规则/HTML/CSS/JS。
- ❌ 在 `astra-core` 引入 workbench/agent 依赖，或任何反向/循环依赖；跨模块直接注入 Mapper/Entity。
- ❌ 手改数据库结构而不写 Flyway/不更新数据库设计文档；把样例数据/占位密钥带入生产。
- ❌ 新增未评审依赖（含 Lombok、其他 UI 库、Agent 框架、WebSocket 等）；引入独立 AI 页面/按场景独立 AI 服务。
- ❌ 前端写业务权限/状态机；用 `localStorage` 存业务数据；用 `v-html` 渲染未清洗内容；复制原型样式/JS。
- ❌ 信任前端传入的 userId/actorId/contextRefs 做权限；管理员接口返回消息正文/代发消息。
- ❌ 写入 Tool 不经用户确认执行；Tool 直连数据库/外部网络；把模型私有推理/密钥/Prompt 原文写入 trace/审计/日志。
- ❌ 提交密钥、`.env`、构建产物、临时文件；绕过 CI/review 强推 main；跳过/删除测试或伪造通过结果。
- ❌ 在 P0 恢复明确剔除的功能（我的工单/工单草稿/会商群/正式答复/时点回放/模拟状态/老检索参数/全局 Prompt 页/数据导入向导/超时提醒/运行监控页/失败注入等）。

---

## 14. 例外与变更流程

1. 任何违反本约束的临时例外必须在 PR 中说明：原因、影响范围、替代风险控制、负责人、截止时间；经模块 owner + 验收角色同意并记录到对应文档/验收记录。
2. **安全、权限、审计、密钥、数据隔离、迁移安全和原型一致性门禁不允许豁免**；如确有业务需要，先修订需求、原型或技术方案并评审后实施。
3. 约束文档自身的变更：由验收角色或模块 owner 提 PR，按相同 CI 门禁合并；长期约束同步 `AGENTS.md`，进度和门禁记录在 `acceptance-gates.md`。
