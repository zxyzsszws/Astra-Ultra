# AGENTS.md — Astra 项目总入口

> 给接手的 agent：**先读本文件**，再按任务查阅 `docs/`；本文件只保留长期有效的入口、角色边界、规则与红线。
> 项目进度、门禁状态、验收记录**不放在本文件**，统一见 `docs/acceptance-gates.md`（及 PR/验收记录）。
> 当前阶段：规划与设计（步骤 1～7）已完成；实现从 **M0 / 门禁 G1** 开始。

## 0. 开工前必须确认（硬性）

在写任何代码、契约、数据库迁移或配置之前，必须先确认以下事项：

1. **确定自己负责的模块/角色**。可选项：`frontend`、`astra-core`（后端基础聊天/账号/审计）、`astra-workbench`（后端工作台）、`astra-agent`（后端 Agent）、`astra-app` + 验收合并、纯文档/设计（只改 `docs/`）。
   - 如果任务没有说明、或你无法判断自己负责哪个模块：**禁止先开发、禁止先改代码/契约/数据库/配置**；必须先向用户说明你的判断和建议，等待用户确认后再动手。
   - 只修改自己负责模块内的内容；不得顺手重构、格式化或覆盖其他模块与原型文件。
2. **确认任务范围**：关联的 `FR-*/BR-*/UC-*`、是否涉及 `docs/openapi.yaml`、数据库迁移、UI 设计/tokens、公共模块 `astra-common`/`astra-app`、跨模块协作。
3. **确认交付与门禁**：对应里程碑/门禁（`docs/acceptance-gates.md`）、必须的测试与证据。
4. **不清楚或发现冲突时停下询问**：需求/文档矛盾、边界不清、需要新增依赖、需要改动其他模块或契约、缺少密钥/环境、门禁无法通过——先向用户确认，不要自行选择或跳过。
5. **GitHub / MCP 协作**：涉及 GitHub MCP、分支/PR、Issue、合入或管理 `main` 时，必须遵守 `docs/github-mcp-workflow.md`：
   - 需要 GitHub MCP 但当前不可用/鉴权失败时，先向用户说明并请其配置；**不要把 API Key/token 写入仓库、文档、日志或 git remote URL**；
   - **固定模块分支**：`frontend → dev/frontend`、`astra-core → dev/core`、`astra-workbench → dev/workbench`、`astra-agent → dev/agent`（已创建）。功能模块 agent **只能在本人负责的 `dev/<module>` 分支开发/提交**，先同步最新 `main`；通过 PR `dev/<module> → main` 提交；**不得自行合并 PR，不得直接改 `main` 或其他模块分支**；经同意的短期分支 `feat/<module>-*` / `fix/<module>-*` 必须从本人 `dev/<module>` 切出并只能合回 `dev/<module>`，不得直接向 `main` 提 PR；
   - 需要修改其他模块/公共模块或新增/变更需求时，**不要先写代码**，通过 GitHub MCP 提交 `[CR]` 变更请求 Issue；由验收/合并负责人评估（驳回或纳入下一轮迭代，紧急情况由用户裁决）；验收接受后按 `[ITER n][<module>]` 迭代任务 Issue（模板 `.github/ISSUE_TEMPLATE/iteration_task.md`）派发；
   - 验收/合并负责人主动检查并评审 PR/Issue/CI、处理合并与冲突、维护 `main` 健康，并按门禁把关；其自身非合并改动走 `chore/acceptance-*` 分支 PR；
   - 当前无模块负责人独立 GitHub 账号映射（统一共享账号 `zxyzsszws`），暂不依赖 `assignees`/`@` 自动通知或唤醒模块 agent：用 Issue 标签（`iteration-task` / `iteration:n` / `module:*`）+ 用户转发/模块 agent 轮询查询领取；**不使用 GitHub Copilot coding agent**。
   - 共享账号发送 PR 评论、行内评论和回复时，首行加本人模块或角色标识（如 `[core]`、`[acceptance]`）。AI 代发须标明。完整标识见 [GitHub 协作流程](docs/github-mcp-workflow.md)。

> 纯只读分析/答疑不需要等模块确认；一旦要修改仓库内容，就必须遵守本节。

## 1. 项目定位

Astra 是一个「事件协同办公」全栈基础版项目：自建聊天 + 工作台事件协作 + 单一通用 Agent 助手 + 系统管理。

- 规划与设计文档在 `docs/`；后端在 `backend/`（Maven 多模块骨架已建）；前端在 `frontend/`（Vue 3 + TS + Vite 骨架已建）；数据库脚本在 `database/`。
- `prototype/` 是**已冻结的旧原型**（vanilla JS，可 `file://` 离线打开），只作视觉/文案/交互参考，**不参与构建、不再迭代**。
- 正式工程代码尚未实现业务功能；开工按 `docs/acceptance-gates.md` 的 M0 → M1 → M2 → M3 → M4 推进。

## 2. 仓库结构

```
D:\edge\design\
├─ AGENTS.md                       # 本文件：唯一总入口（长期有效规则）
├─ .github\
│  ├─ PULL_REQUEST_TEMPLATE.md     # PR 模板（功能模块提交用）
│  └─ ISSUE_TEMPLATE\
│     ├─ change_request.md         # [CR] 变更请求 Issue 模板
│     └─ iteration_task.md         # [ITER n][module] 第 N 轮迭代任务 Issue 模板
├─ docs\
│  ├─ requirements.md              # 需求规格（FR/BR/UC、P0/P1、范围）
│  ├─ domain-model.md              # 领域模型、状态机、模块边界、Tool 与审批
│  ├─ ui-design.md / design-tokens.json  # Figma-ready UI/UX 设计与 token
│  ├─ database-design.md           # 数据库设计（表/索引/约束/样例口径）
│  ├─ openapi.yaml / api-design.md # OpenAPI 契约与接口说明（错误码/SSE/权限）
│  ├─ technical-design.md          # 技术方案（架构/安全/SSE/部署/测试）
│  ├─ development-constraints.md   # 开发约束（模块/编码/Git/安全/测试/文档）
│  ├─ acceptance-gates.md          # 验收门禁 G0～G5、UC 验收、PR 自检、发布检查
│  ├─ parallel-development.md      # 四线并行接入、公共文件归属、Java 接口与联调顺序
│  ├─ github-mcp-workflow.md       # GitHub MCP 配置、PR/Issue、变更请求与验收合并流程
│  └─ prototype-inventory.md       # 原型功能分类清单（需求/设计/剔除/不纳入/P1）
├─ database\
│  ├─ 01_schema.sql                # MySQL 8 DDL（24 张表）
│  ├─ 02_seed_sample.sql           # 样例数据（仅开发/测试）
│  └─ README.md                    # 导入说明
├─ backend\                        # Spring Boot 3 Maven 多模块骨架
│  ├─ pom.xml
│  ├─ astra-common / astra-core / astra-workbench / astra-agent / astra-app
│  └─ README.md
├─ frontend\                       # Vue 3 + TypeScript + Vite 骨架
│  ├─ src\ (api/sse/stores/router/components/features/styles/utils/views)
│  └─ README.md
└─ prototype\                      # 冻结原型（只读参考，不参与构建）
   ├─ fusion.html / 融合版.html
   ├─ fusion-*.js / fusion-*.css / assistant.*
   ├─ chat-data.js
   └─ A\events.js
```

## 3. 阅读顺序与权威性

按任务阅读以下文档（不要只凭本文件做实现决策）：

1. `docs/requirements.md`：范围、角色、`FR-*`、`BR-*`、`UC-*`。
2. `docs/domain-model.md`：模块边界、领域实体、状态机、Tool、审批、表归属。
3. `docs/ui-design.md` + `docs/design-tokens.json`：P0 页面/组件/状态/文案/Figma 交接。
4. `docs/technical-design.md` + `docs/openapi.yaml` + `docs/api-design.md`：技术实现、接口契约、错误码、SSE 事件。
5. `docs/database-design.md` + `database/`：表结构、迁移与样例数据。
6. `docs/parallel-development.md`、`docs/development-constraints.md` 与 `docs/acceptance-gates.md`：开发前必读的约束、PR 清单、门禁与验收。
7. `docs/github-mcp-workflow.md`：GitHub MCP 配置/API Key 规则、角色分工、PR 流程、`[CR]` 变更请求、验收负责人合并与管理 main 的规则。
8. `docs/prototype-inventory.md`：需要对照旧原型功能时查阅其分类。

规则：

- **文档冲突先停下更新文档**，不要在代码里私自选择；修改需求/模型/UI/契约/数据库/技术方案时同步更新对应文档。
- 文档中提到的 `fusion.css`、`fusion-work.js`、`fusion.html` 等原型文件均在 `prototype/` 下。
- 文档未覆盖的新决策，先补充/修订文档并记录原因，再实现。

## 4. `prototype/` 冻结规则（重要）

`prototype/` 是**只读冻结参考**，用于视觉/文案/交互对照，不是正式工程代码：

1. **禁止**修改、重命名、移动、删除、新增 `prototype/` 下任何文件（含 HTML/CSS/JS、`chat-data.js`、`A/events.js`）。
2. **禁止**正式工程依赖、引用或打包 `prototype/` 里的文件；它不参与构建、测试、部署。
3. **禁止**直接复制原型 JS 的业务逻辑/规则引擎/本地存储实现到正式代码；需要实现时按 `docs/requirements.md` 与 `docs/domain-model.md` 在后端领域模型内重新实现。
4. 原型仅通过 `file://` 离线查看：`prototype/fusion.html`（规范入口）或 `prototype/融合版.html`（等价别名）。
5. `prototype/chat-data.js` 与 `prototype/A/events.js` 仅作为测试样例数据来源（已转成 `database/02_seed_sample.sql`），不要回写或格式化原型。
6. 不要“回改原型”体现新需求；新需求只落在正式工程和 `docs/` 中。

**明确已剔除、不要从原型带回的功能**（完整见 `docs/prototype-inventory.md`）：

- 独立 AI 页面、按场景独立 AI 助手、旧本地规则问答/摘要/工单抽取引擎；
- 工作台：截止时点回放/自定义时段、我的工单及工单草稿、并发事项演示、内嵌/侧栏助手、本地新增问题提示；
- 回复：会商群/自动建群/会商回原群、正式答复开关、主管查看下属私聊、跨部门查阅申请与时间窗授权；
- 消息：自动登记问题、模拟发送异常/模拟事件、已读/送达模拟、附件、撤回；
- 系统管理：数据导入向导、超时与提醒、运行监控页、失败注入、旧检索参数、全局系统 Prompt 配置页；
- 演示机制：身份切换、`localStorage` 持久化、模拟状态/分支/授权覆盖。

> P1 后置：工作回顾、数据看板、Agent 个人记忆与偏好、个人 Skill（创建/分享/审核）。

## 5. 长期有效的产品与技术红线

| 项 | 约束 |
|---|---|
| 后端 | Java 17 + Spring Boot 3.3.x + Maven 多模块：`astra-common` / `astra-core` / `astra-workbench` / `astra-agent` / `astra-app`；MyBatis-Plus；MySQL 8 + Redis 7；Flyway 迁移；不用 JPA/Spring Cloud/Lombok（未批准依赖不得引入） |
| 模块依赖 | `app → agent/workbench/core`、`agent → workbench/core`、`workbench → core`、`core → common`；禁止反向/循环；模块间只走公开接口/DTO，禁止跨模块 Mapper/Entity/表访问（ArchUnit 固化） |
| 前端 | Vue 3 + TypeScript + Vite + Pinia + Vue Router；Element Plus 按需；设计 token 以 `docs/design-tokens.json` 为准；只通过 REST/SSE 交互，不承载权限/业务规则 |
| 数据归属 | 表前缀：`iam_*/chat_*/audit_*`（core）、`wb_*`（workbench）、`agent_*`（agent）；`audit_log` 只追加；样例数据仅开发/测试 |
| AI 形态 | **单一通用 Agent + 全局弹窗**；场景能力是 Tool（不是独立 AI 服务/页面）；Harness 负责规划循环/Tool 调度/审批/超时/执行过程；OpenAI 兼容协议（`base_url/model/api_key` 服务端加密脱敏）；回答 SSE 流式，统一 REST+SSE（不用 WebSocket） |
| P0 Tool | `analyze_event`、`summarize_conversation`、`draft_reply`（只读自动执行）；`create_question`、`create_task`（写入，用户本人弹窗确认后才执行）；模型不得直连数据库/越权 |
| Agent 入口 | 全局按钮打开弹窗；工作台详情 Agent 按钮自动填 `@this`；消息页仅保留「AI 总结」入口；无独立 AI 页面；单条消息解读/近 N 天总结仅作同一摘要 Tool 可选参数 |
| 权限 | 四角色（一线/运维/业务管理/系统管理员）；业务数据按会话成员关系服务端校验；管理员不读消息正文、不代发、不进入业务会话/工作台；无多租户/身份切换/模拟授权 |
| 关键简化规则 | 回复问题即置为「已回复·待确认」（无正式答复开关）；后端消息发送幂等（BR-13）；不自动建会商群；模型配置无旧检索参数/全局 Prompt 页；Skill 提示词由各 Skill 模板维护；P0 问题状态只强制创建/指派/答复流转 |
| 范围 | P0：登录/JWT、消息聊天、通讯录、工作台、Agent 弹窗与 Tool、系统管理（用户与权限/Skill/模型配置/审计日志）；P1：工作回顾、数据看板、Agent 个人记忆偏好与个人 Skill |

## 6. 开发与协作规则（摘要，完整见约束文档）

必须遵守 `docs/development-constraints.md` 与 `docs/acceptance-gates.md`，重点：

- **工作流**：确认角色/模块与范围 → 读相关文档/契约 → 更新文档/契约（如需要）→ 实现 → 跑测试/契约/门禁 → 更新文档并报告。接口先改 `docs/openapi.yaml` 再实现；数据库只走 Flyway 迁移并同步 `docs/database-design.md`。
- **Git/评审/GitHub MCP**：`main` 受保护，走分支 + PR；PR 关联 `FR/BR/UC`、写验证结果；普通和公共 PR 均无需人工批准，验收负责人核对 CI 与合并门禁；禁止提交密钥/构建产物/临时文件；禁止修改 `prototype/`。GitHub MCP/模块分支 `dev/<module>`/PR/Issue/`[CR]` 变更请求/`[ITER n]` 迭代任务/验收合并职责按 `docs/github-mcp-workflow.md` 执行：功能模块只在自己的 `dev/<module>` 开发，不主动做越界变更，先提 `[CR]` Issue；验收/合并负责人负责 main、评审合并、创建迭代任务与评估变更请求。
- **后端**：Controller 只做路由/校验/权限注解/DTO；业务规则与事务在 Service；严禁跨模块 Mapper/Entity；所有权限从服务端 `CurrentUser` 取；写操作记审计（不含正文/密钥/Prompt/私有推理）。
- **Agent/Tool**：只能注册 5 个 P0 Tool；Tool 调用 core/workbench 公开服务并带当前用户上下文；写入 Tool 必须审批挂起/本人确认/二次校验/记审计；SSE 事件类型与 payload 遵守 `api-design.md`；不把模型私有推理写入 trace/日志；新增 Tool 先改文档并评审。
- **前端**：REST 统一走 `src/api`，SSE 统一走 `src/sse`；权限只做展示；Markdown 经 DOMPurify；使用设计 token 与 `ui-design.md` 的状态/文案；禁止复制原型 HTML/CSS/JS；未批准依赖不得引入。
- **测试**：改逻辑先补测试；后端 `mvn verify`（单测 + ArchUnit + Testcontainers 集成）、前端 `lint/typecheck/test:unit/build`、契约校验、Flyway 迁移验证、Playwright E2E；Agent 用 Stub LLM，CI 不依赖真实模型；真实模型仅手动联调。
- **门禁与缺陷**：按 `docs/acceptance-gates.md` 的 G0～G5 与 S0～S3 执行；S0/S1 阻断合并/发布；安全/权限/审计/密钥/数据隔离/迁移安全不允许豁免。
- **验证命令与当前构建状态**：见 `docs/acceptance-gates.md` §5/§9 与各模块 README；不要在本文件维护临时命令输出或进度状态。

## 7. 本文件的维护原则

- 这里只放**长期有效**的入口信息、角色边界、冻结规则、不可违反的红线和工作流。
- 不要在这里追加阶段性进度、某次验证结果、命令输出、个人环境路径、已关闭问题、临时 TODO 或大段实现细节；这些放到 `docs/acceptance-gates.md`、对应设计文档、模块 README 或 PR 描述中。
- 只有仓库结构、角色边界、红线或入口变化时才更新本文件；更新时同步检查 `docs/development-constraints.md` / `docs/acceptance-gates.md` 是否一致。
