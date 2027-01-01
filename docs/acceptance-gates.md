# Astra 验收门禁与检查表 · Iter 3

| 项目 | 内容 |
|---|---|
| 版本 | Iter 3（已确认的目标，交付进度见验收门禁） |
| 日期 | 2027-01-01 |
| 状态 | 生效 |
| 依据 | `docs/requirements.md`（FR/BR/UC）、`docs/development-constraints.md`、`docs/technical-design.md`、`docs/openapi.yaml`、`docs/ui-design.md`、`docs/database-design.md` |

> 目的：定义每个阶段**能否进入下一阶段 / 能否合并 / 能否发布验收**的客观门禁、必须提交的证据与责任人。门禁未通过不得进入下一里程碑；例外必须按 §6 记录。

---

## 1. 门禁总览

| 门禁 | 对应阶段 | 目的 | 状态 |
|---|---|---|---|
| **G0 文档与契约冻结** | 计划阶段（步骤 1～7） | 需求/领域/UI/DB/API/技术/约束/门禁全部完成并评审 | 团队评审项已勾选，签署记录链接待归档 |
| **G1 工程基线（M0）** | 骨架可构建、迁移可跑、CI 骨架 | 工程、配置、迁移、测试与 CI 基础可复现 | 前端已合入，放行记录待核（§9） |
| **G2 核心能力（M1）** | 登录/账号/通讯录/会话消息/聊天 SSE/基础审计 | core 功能与权限/幂等/实时基础验收 | 待做 |
| **G3 工作台（M2）** | 工作台列表/详情/答复/个人待办 | 协同领域规则与可见性验收 | 待做 |
| **G4 Agent（M3）** | 左栏 Agent、Harness/SSE/6 Tool/审批 + 技能模型配置 | 单 Agent 流程、执行过程、写入审批验收 | 待做 |
| **G5 系统管理与全链路验收（M4）** | 用户角色/审计页面、前后端联调、全量 E2E/安全/视觉、发布包 | P0 整体验收与演示/发布准备 | 待做 |

---

## 2. 各门禁进入/退出条件与证据

### G0 文档与契约冻结

**进入条件**：步骤 1～6 文档与步骤 7 约束/门禁已完成。
**必须满足（退出条件）**：

- [x] `docs/requirements.md`、`docs/domain-model.md`、`docs/ui-design.md` + `docs/design-tokens.json`、`docs/database-design.md`、`docs/technical-design.md`、`docs/openapi.yaml` + `docs/api-design.md`、`docs/development-constraints.md`、`docs/acceptance-gates.md` 存在且互相引用一致。
- [x] `docs/openapi.yaml` YAML 解析通过、`$ref` 无失效（以 `npm run api:check` 输出为准）。
- [x] `database/01_schema.sql` 表/列/FK 结构校验通过（24 表/47 外键），样例 seed SQL 生成并记录口径。
- [x] `prototype/` 只读与授权替换规则写入 `AGENTS.md`；正式代码未依赖/复制静态稿。
- [x] `backend/` 五模块骨架 `mvn -B -DskipTests package` 通过；`frontend/` 骨架 `npm install && npm run build` 通过。
- [x] 团队评审：各模块负责人对范围/契约/模块边界/约束签字确认（评审记录写入 PR/会议记录/文档评审表）。

### G1 工程基线（M0）

**进入条件**：G0 通过；前后端负责人准备开工。
**必须满足（退出条件）**：

- **后端**
  - [x] `backend/astra-app/src/main/resources/db/migration/V1__baseline.sql` 可从空库 Flyway 执行成功（不含 CREATE DATABASE/USE/DROP），与 `database-design.md` 一致；
  - [x] `database/02_seed_sample.sql` 可在迁移后导入成功（重复导入按预期处理/明确失败行为），实际 MySQL 8 验证记录；
  - [x] `astra-common` 统一响应/错误码/`CurrentUser`/全局异常处理落地；`astra-app` SecurityFilterChain 空基线启动成功（`/actuator/health` 200）；
  - [x] ArchUnit 基础测试加入 `mvn verify`；
  - [x] Docker Compose（mysql/redis/backend/frontend）可按技术方案启动或至少 compose 配置与 Dockerfile 就绪；Nginx SSE 配置验证；
  - [x] 测试骨架：后端至少 1 个单测 + 1 个集成测试（Testcontainers）通过；按 §5 启用容器的 Maven 验证通过。
- **前端**
  - [x] ESLint + Prettier（如需）配置完成，`npm run lint` 可用；
  - [x] `npm run typecheck`、`npm run test:unit`、`npm run build` 均通过；
  - [ ] 设计 token CSS Variables 从 `design-tokens.json` 完整落地；路由/布局壳/登录占位可用（可后续迭代）；
  - [x] Playwright 骨架与测试脚本加入，能打开前端并输出结果（E2E 用例可随后续里程碑扩充）。
- **契约/流程**
  - [x] OpenAPI 契约校验脚本接入（YAML 解析 + `$ref` + 关键 schema 检查）；前端 API 类型/mock 生成方式确定；
  - [x] PR 模板、CI 流水线草案、分支保护规则建立；
  - [x] 模块 README 与本文件 §5 记录构建/测试/lint/E2E 命令。

**证据**：CI 运行链接/本地命令输出、迁移日志、compose 状态、PR 模板、`mvn verify` 与 `npm run build/lint/test` 结果。

### G2 核心能力（M1）

**范围**：`astra-core` 认证/JWT、账号（仅基础查询/登录所需）、部门/通讯录、会话/消息/搜索/引用/@/幂等、聊天 SSE、审计服务与消息相关审计；前端登录、外壳、消息页、通讯录（可分批合并但门禁按里程碑整体验收）。
**退出条件**：

- [ ] 后端单测/集成/ArchUnit 通过；`mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify`；
- [ ] 前端 `lint/typecheck/test:unit/build` 通过，消息/登录/通讯录页面关键交互与状态实现；
- [ ] 下列 P0 验收用例通过（可用自动化或记录后的手工+自动化组合）：**UC-01、UC-02、UC-03**（见 §3）；
- [ ] 安全基线检查通过：登录失败/停用账号/非成员越权/管理员隔离/Secrets 不泄露/消息幂等重复提交（见 §4.1）；
- [ ] OpenAPI 契约测试覆盖 M1 全部接口，无与契约不一致项；
- [ ] 本阶段无 S0/S1 缺陷（见 §6）。

### G3 工作台（M2）

**范围**：`astra-workbench` 事件/证据/问题单/任务/个人待办领域与读模型、答复编排、工作台接口；前端工作台列表/详情/消息标签定位/就地回复/个人待办/左栏显式引用。
**退出条件**：

- [ ] `mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify`（含 workbench 单测/集成/ArchUnit）与前端构建/测试通过；
- [ ] **UC-04** 全流程通过（列表分类/搜索/分页、详情、来源消息、可见性裁剪、回复→问题 `REPLIED`、引用校验、无权限拒绝、个人待办）；
- [ ] 可见性/越权专项测试通过（不可读消息证据/摘要不得出现；独立问题 `question` item 可打开）；
- [ ] 前端工作台关键状态（空/加载/错误/只读/无权限）与文案符合 `ui-design.md`；
- [ ] 无 S0/S1 缺陷。

### G4 Agent（M3）

**范围**：`astra-agent` Harness、Stub LLM、SSE 进度与重连、六个 Tool、用户级互斥、长摘要、可编辑审批、Skill/模型配置、审计及左栏联动。
**退出条件**：

- [ ] 后端按 §5 启用容器验证。Harness Stub 测试覆盖正常文本、tool_call、只读 Tool、写入 Tool 审批确认/拒绝/超时/取消、非法/非白名单 Tool、权限失败、SSE 重连 `afterSeq` 回放、步数/超时限制；
- [ ] 6 个 Tool 均只通过 core/workbench 公开服务执行，权限与领域测试通过；
- [ ] **UC-05、UC-06、UC-07** 通过（见 §3；含前端左栏与审批卡联调）；
- [ ] 安全/真实性检查：模型不直接查库、Tool 白名单与参数 schema、审批仅本人、无私有推理 trace、API Key 仅服务端密文/掩码、审计记录完整（§4.2）；
- [ ] 前端组件测试（ApprovalCard/TraceTimeline/SSE 客户端/ContextChip 等）与构建通过；
- [ ] 无 S0/S1 缺陷。

### G5 系统管理与全链路验收（M4）+ 发布门禁

**范围**：`astra-app` 装配、系统管理 4 项（用户与角色、Skill 管理、模型配置、审计日志）前后端、全链路联调、Docker Compose 演示环境、安全/视觉/E2E 全量验收。
**退出条件（全部满足）**：

- [ ] 后端 `mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify`、前端 `npm ci && npm run lint && npm run typecheck && npm run test:unit && npm run build` 全部通过；
- [ ] Flyway 在空 MySQL 8 执行成功，seed 导入成功，关键约束（幂等、唯一、外键、审计只追加）验证通过；
- [ ] E2E 全量 P0 用例（UC-01～UC-08）通过；视觉检查覆盖 `ui-design.md` P0 页面 1440 基准与 ≥1024 适配（关键页截图记录）；
- [ ] 安全验收清单（§4.1）全部通过；无 S0/S1 缺陷；S2 缺陷已修复或有书面验收豁免（§6）；
- [ ] Docker Compose 一键启动（mysql/redis/backend/frontend）健康；Nginx 反代 REST/SSE 正常、前端刷新/深链正常；`.env.example` 可用、仓库无密钥；
- [ ] 审计/日志/监控检查：`/actuator/health` 仅内网/健康；日志无正文/密钥；审计可筛选分页；
- [ ] 发布/演示检查表（§7）完成；文档与实现一致（OpenAPI diff、数据库设计同步）；`AGENTS.md` 更新。
- [ ] 验收角色签字 + 模块负责人确认。

---

## 3. P0 验收场景（与 `requirements.md` §4 对齐）

> 每个场景须在 G2～G5 对应里程碑运行；E2E 应尽量自动化，不能自动化的证据需记录（步骤/截图/日志）。测试数据使用样例库账号（`U011/U008/U005/SA01`，默认密码 `Astra@2026`，仅测试环境）。

| 场景 | 关键步骤 | 通过标准 | 主要需求 |
|---|---|---|---|
| **UC-01 登录与身份识别** | 正确账号密码登录；错误密码；停用账号登录；过期/无 token 访问；退出 | 正确登录返回 JWT 并进入首页；错误统一提示不泄露账号存在；停用账号被拒（凭据正确时提示停用）；无效 token 401；退出后受保护接口 401；审计记录登录失败/管理操作 | FR-AUTH-01～05、BR-02/08 |
| **UC-02 会话与消息** | 会话列表筛选/搜索；打开会话历史分页；发送消息；引用回复；@成员；重复提交；非成员访问 | 消息落库并即时可见；引用正确、@ 仅活跃成员；重复请求返回同一 messageId 不重复落库/审计；非成员 403/404；SSE `message.created` 收到（或断线轮询兜底）；会话摘要/排序更新 | FR-MSG-01～11、BR-02/13 |
| **UC-03 通讯录** | 部门/人员列表、搜索；资料卡；发起单聊；停用账号禁发 | 列表/搜索准确；资料卡含共同群聊；发起单聊获取或创建唯一 DIRECT 会话并跳转；停用账号不可发消息 | FR-DIR-01～05 |
| **UC-04 工作台协作** | 分类（与我相关/其他可见/全部）/搜索/分页；事件详情；来源消息；填写回复（含引用证据/可选问题/目标会话）发送；越权会话/证据尝试；个人待办增改删；独立问题 `question` 详情 | 列表字段/计数/排序正确；详情只显示可见证据/问题/任务；来源消息可定位；回复真实落库并生成消息/审计；带 questionId 时问题置 `REPLIED`；普通消息不改状态；目标会话不可写或引用不可读/跨会话证据被拒绝；个人待办仅负责人本人可操作、刷新仍在、不改任务；跨问题不串草稿；快捷筛选匹配项完整定位 | FR-WB-01～13、FR-MSG-10、BR-03/04/14 |
| **UC-05 Agent 查询及分析** | 左栏查询 → 打开卡片 → 显式引用事件/问题 → 分析与追问 → 移除引用 | `query_workbench`、`analyze_event` 事实可验证；拒绝伪造或不可见引用，卡片按最新权限刷新，历史回答及时间保留，无私有推理 | FR-WB-09/12/13、FR-AGENT-01～05/10 |
| **UC-06 消息摘要与回复草拟** | 左栏选择会话或消息 → 指定范围 → 分批进度和覆盖 → 定位原文 → 草拟 | #32 完整覆盖测试通过，引用可追溯；空窗不扩查，部分覆盖明示，`draft_reply` 不代发 | FR-MSG-07/12、FR-AGENT-01/05/11 |
| **UC-07 Agent 创建问题单/任务（写入审批）** | 要求 Agent 创建任务/问题单 → 观察审批卡 → 补齐并修改参数，分别确认/取消；过期/重复确认；无权限事件/负责人 | 写入 Tool 先 `approval_required` 挂起（Run `WAITING_APPROVAL`）；确认后执行落库、返回最终回答、审计 `TASK_CREATED/QUESTION_CREATED` + 审批记录；取消/超时不落库并回传拒绝；仅 Run 所属用户可审批；同参幂等，异参冲突，执行值与批准版本一致；越权/无效参数被拒绝且不产生半成品；执行过程可回看 | FR-AGENT-04～09、BR-05/06/07/08/13 |
| **UC-08 系统管理** | 管理员登录；搜索/停用/启用账号；修改角色（含最后管理员/内置管理员保护）；新建/编辑/启停 Skill（含工具白名单校验）；修改模型配置（apiKey 省略/覆盖/脱敏/连通性测试）；审计日志筛选分页；删除接口/管理员访问业务接口 | 操作生效并写审计；内置管理员不可停用、不能移除最后一个管理员；Skill 仅允许 6 个 Tool 白名单，停用/不存在不可执行；模型配置 Key 只返回掩码、保存后加密、测试真实返回；审计只读/可筛选/分页/不含正文；管理员无法读消息正文/代发/进业务工作台；普通用户无法访问 `/api/admin/**`（403） | FR-ADMIN-01～05、FR-AUTH-03/05、BR-08/09/10 |

---

## 4. 非功能与专项验收清单

### 4.0 Iter 3 专项门禁（T21，全部待验）

| 归属 | 必须提供的证据 |
|---|---|
| G2/G3 · F1/F2 | 1440、1024、窄屏与键盘；拖动恢复、单栏切换、消息常驻、同对象去重、10 页达限、空白页唯一、深链接和历史返回。刷新保留草稿，关闭后可恢复或丢弃；退出、撤权和换账号无残留，存储无聊天记录、事件正文及回答。 |
| G2/G3 · C2/W1/W2/F2/F4 | 多条件筛选、列表行与匹配数分别核对；多个问题/任务全部定位，独立问题与不可见父事件；时间线多答复、来源定位与返回、撤权不回显；换会话清不兼容引用，普通消息不改状态，绑定发送只执行一次。 |
| G4 · C1/A2 · #32 | 固定时钟、1,500 条稀疏 ID、跨页同毫秒、长正文及混合会话。与授权基准逐项对比 ID、顺序、唯一数和首尾；用 Stub 捕获每批实际输入和分段重组，核对每条全文、所有成功批次进入归并，重试不重复计数。测试页长 1/99/100、空窗、尾页、并发插入、迟提交、游标重放/篡改/越界、跨用户及撤权。只有实际全量成功才允许 COMPLETE。 |
| G4 · A1/A2/F3 | 16 步含最终回答，普通 120 秒、长摘要 900 秒、批次并发 ≤2、瞬时重试 ≤1、连续三次等价失败提前停止；停止、SSE 断线回放、服务重启、部分覆盖不误写。两窗口同时启动同用户不同会话仅一个成功，另一方 409 可恢复；不同用户不互斥。 |
| G4 · F3/F4/A1 · #38 | 四类引用混选、重复、20/21 边界、缺省/空/替换、历史卡片新鲜度及权限。选择消息和事件 → 总结 → 编辑并确认问题/任务 → 核对最终落库与脱敏审计。必填缺失、改错工具、越权、过期、拒绝、异参并发、同参重试、事务回滚均有反例。 |
| G5 · 全线 | UC-01～08 全量回归；通用六工具和显式 Skill 白名单、管理隔离、新库及升级迁移、OpenAPI 与真实响应对比、三项 CI 与 Compose/Playwright 证据。CI 只用 Stub，真实模型手动联调另记，不能替代可复现的覆盖测试。 |

### 4.1 安全与权限（每个里程碑相关项必跑；G5 全量）

- [ ] 无 token/过期 token/篡改 token 访问受保护接口 → 401；停用账号旧 token → 401/403。
- [ ] 登录失败提示不泄露账号是否存在；连续失败触发限流（如实现，429 可接受）。
- [ ] 非会话成员读会话/消息/发送 → 403/404；无权会话不出现在列表。
- [ ] 工作台证据/问题/任务按可见消息裁剪；直接请求不可见事件/问题 → 404/403；摘要不含不可读消息内容。
- [ ] 管理员接口仅 ADMIN；管理员 token 调业务接口被拒；管理员无法读取消息正文/代发消息；管理员页面不显示业务正文。
- [ ] 工作台回复校验目标会话可写、引用证据同会话可读；失败不发送、不改问题状态、不写答复记录。
- [ ] 写入 Tool 必须本人审批；审批过期/取消/拒绝不产生业务数据；重复确认幂等；审批越权返回 403。
- [ ] Tool 白名单、参数 schema、服务端权限二次校验（Stub/测试覆盖越权/非法 tool）。
- [ ] Redis/DB/日志/响应/审计中无密码、JWT secret、API Key 明文、完整消息正文、Prompt 原文、模型私有推理。
- [ ] 前端 Markdown/Agent 回答经 DOMPurify 清洗；XSS 输入不执行脚本；无未清洗 `v-html`。
- [ ] 幂等：并发/重复发相同消息只落一条；重复回复不重复推进问题状态/不重复答复记录。
- [ ] `.env`/密钥未进 git；样例密码/占位 Key 不用于生产；CORS/安全头/Actuator 配置符合技术方案。

### 4.2 Agent / Harness 专项

- [ ] Stub `LlmClient` 测试通过：普通文本、工具调用、只读 Tool 自动执行、写入 Tool 挂起、确认/拒绝/超时/取消、非法/非白名单 Tool、权限拒绝、异常/超时、重连 `afterSeq` 回放。
- [ ] 同一用户跨会话同时仅一个活跃 Run（409）；步数/超时限制生效；取消后无僵尸 RUNNING、无写入。
- [ ] SSE 事件顺序/格式/心跳/断开重连正常；事件先落库再推送；`trace_event` 可回看且不含私有推理。
- [ ] 6 个 Tool 与 `domain-model.md` §3.4.3 对应；Skill `allowedTools` 仅 6 个合法 Tool；停用/禁用的 Skill 不可运行。
- [ ] 模型配置：`api_key_encrypted` 密文存储，接口仅返回掩码；连通性测试不泄露 Key；`base_url/model/temperature/max_tokens/timeout` 校验生效；无旧检索参数/全局 Prompt 字段。
- [ ] 真实模型手动联调记录（可选，需环境真实 Key，不入 CI）。

### 4.3 数据库与迁移

- [ ] Flyway 空白库从 V1 起执行成功（V2... 增量也顺序成功）；`flyway_schema_history` 正常。
- [ ] 24 张表/模块前缀/关键唯一约束/外键/CHECK 与 `database-design.md` 一致；无被剔除功能的表（工单/授权/通知/模拟字段等）。
- [ ] 样例数据可导入，数量与文档一致；重复导入/FK/唯一约束行为符合预期（开发重置脚本或重复迁移策略明确）。
- [ ] `audit_log` 只追加（无 UPDATE/DELETE 接口）；软删/停用规则正确。
- [ ] 数据库设计变更均有文档+迁移脚本+样例更新，无手工改库。

### 4.4 前端 / UI / 可访问性

> 按 [Iter 3 交互规范](ui-design.md#iter-3-workspace) 验收，迁移前画板仅供核对保留功能。

- [ ] Iter 3 双栏事件界面（UC-04/05）：按[图 04～06](prototype-inventory.md)核对 A 型概览卡、四个页签、多问题与多条答复、无头像的讨论节点及无底色的问题状态。验证时间链接在右侧常驻消息标签定位与返回、撤权不回显、就地回复不串问题。以正式页面和测试数据取证，静态稿不计作通过证据。
- [ ] P0 页面/组件按 `ui-design.md` §4 实现：登录、外壳、工作台列表/详情/来源消息定位、消息/会话弹窗、通讯录、常驻 Agent（含审批卡/时间线/错误/空态）、系统管理 4 tab。
- [ ] 状态齐全：空/加载/错误/只读/无权限；关键文案去演示化（无“模拟/本地规则/时点/工单/演示”等，除测试数据/隐藏层不出现）。
- [ ] 设计 token 一致（颜色/字阶/间距/圆角）；Element Plus 主题覆盖；无大量硬编码色值。
- [ ] 1440×900 基准与 ≥1024 适配；桌面 Chrome/Edge 最新两个大版本；无致命控制台错误/未处理 Promise。
- [ ] 键盘可达/焦点管理（弹窗焦点陷阱/关闭归还焦点）、对比度符合 `ui-design.md` §2 检查、按钮/输入有可读 label。
- [ ] Agent 左栏：四类对象 chip、流式内容、执行过程折叠/展开、审批等待/确认中/成功/失败/取消/超时六态、重试/停止、断线重连无重复/丢消息；不展示私有推理。
- [ ] 无 `prototype/` 代码/样式复制；无未批准依赖；`npm run build` 产物正常。

### 4.5 部署 / 运维 / 演示

- [ ] Docker Compose 启动 mysql/redis/backend/frontend；healthcheck 正常；`/actuator/health` 仅健康信息。
- [ ] Nginx：静态资源缓存、SPA history fallback、`/api` 反代、SSE 关闭 `proxy_buffering`/长读超时/无 gzip 干扰；刷新深层路由不 404。
- [ ] 环境变量覆盖默认配置；`.env` 不入库；生产 profile 不导入样例/不启用 Swagger UI 公开暴露（按部署策略）。Compose 默认 `db-seed` 仅用于本地演示/测试，生产设置 `ASTRA_SEED_SAMPLE=false` 或不启用该服务。
- [ ] 服务重启/SSE 重连/Agent 中断恢复行为可接受；日志含 requestId 便于排查；无敏感日志。
- [ ] 演示脚本：账号准备、样例数据、模型配置、核心演示路径（UC-01～08）预演通过；备份/重置方式明确。

---

## 5. 构建与测试命令（门禁执行口径）

> 以[根目录验收步骤](../README.md)和 `.github/workflows/verify.yml` 为准。普通 `mvn -B verify` 仅供无 Docker 时局部自检，不能作为集成通过证据。

| 层 | 命令（工作目录） | 门禁要求 |
|---|---|---|
| 后端编译+单测+ArchUnit+集成 | `mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify`（backend，无 Docker 本地用 `mvn -B verify`） | G1 起每次 PR/CI 必须通过；无 Docker 本地可跳过 Testcontainers 标签，但 CI 必须跑 |
| 前端安装/类型/构建 | `npm ci && npm run typecheck && npm run build`（`frontend/`） | 每次 PR/CI 必须通过 |
| 前端 lint | `npm run lint`（`frontend/`） | M0 配置 ESLint 后必须通过 |
| 前端单测 | `npm run test:unit`（`frontend/`） | 必须通过；关键组件/store 有测试 |
| 契约校验 | `npm run api:check`（frontend）及后端契约测试 | PR 改接口时必跑；G1 起每次 CI |
| 数据库迁移/样例 | 空 MySQL 8 执行 Flyway + 导入 seed（Docker/CI 脚本） | G1/G5 必跑；变更迁移必跑 |
| Compose / E2E | 根目录先 `cd backend && mvn -B -DskipTests package`，再 `docker compose up -d --build --wait --wait-timeout 240`（校验 `db-seed` 与样例数据），在 frontend 设置 `ASTRA_E2E_URL` 后 `npm run test:e2e` | G1 启动冒烟。G2～G5 各里程碑对应用例必须通过；G5 全量 |
| 视觉/可访问性检查 | 关键页截图对比 + 手工检查（记录到验收记录） | G3/G5 前完成 |
| OpenAPI diff* | 运行时 Springdoc 与 `docs/openapi.yaml` 对比 | G4/G5 前无未解释差异 |

- 任何跳过/失败命令必须在 PR/验收记录中写明原因、风险与批准人；**不允许静默跳过**。
- CI 顺序建议：`backend verify`、`frontend ci/typecheck/build/lint/test` 并行 → 契约/迁移校验 → 启动测试栈 → E2E（合并前/夜间；main 保护门禁必须包含核心 E2E 或等价检查）。

---

## 6. 缺陷分级、合并与豁免规则

### 6.1 缺陷等级

| 等级 | 定义 | 示例 | 门禁处理 |
|---|---|---|---|
| **S0 Blocker** | 阻断主流程/数据损坏/安全严重漏洞 | 无法登录/启动失败；越权读取消息/管理员读正文；密钥泄露；写入 Tool 未确认即写库；迁移失败 | 立即修复；禁止合并/发布 |
| **S1 Critical** | 核心 P0 功能不可用或严重错误 | 消息发送失败/重复提交产生重复消息；工作台回复未改问题状态；审批可被他人确认；Agent 流程卡死/死循环；审计缺失关键操作 | 修复后复测；禁止合并/发布 |
| **S2 Major** | 主要功能异常但有绕过/影响有限 | 某筛选/搜索失效；非关键状态展示错误；E2E 边缘流程失败；性能明显退化 | 发布前修复，或有书面豁免（验收角色+owner） |
| **S3 Minor** | 体验/文案/样式小问题 | 文案不统一、对齐/间距小偏差、非关键提示 | 可进入 backlog，不阻断门禁 |

### 6.2 合并规则

- 所有变更通过 PR 进入 `main`。普通、跨模块和公共 PR 均不要求人工评审或批准。验收负责人可合并本人提交的验收 PR。模块负责人不得自行合并。
- 分支须包含最新 `main`。最新提交对应的 `backend`、`frontend`、`compose` 必须全部通过，所有讨论已解决且无 S0/S1 缺陷。前端改动附关键页面截图/录屏；接口/迁移改动附对应文档与测试结果。
- 共享账号的验收结论和复验记录写在 PR 时间线，标明核对人或角色、所审提交 SHA、CI 证据和剩余阻断项。关联 Issue 跟踪修复与进度，具体见 [GitHub 协作流程](github-mcp-workflow.md)。
- 阻断项：任何 S0/S1；密钥泄露；未经用户明确授权变更 `prototype/` 或将底稿替换混入业务开发；跨模块 Mapper 违规；未更新 OpenAPI 的接口变更；未提供迁移脚本的表结构变更；跳过测试。
- 所有 PR 合入 `main` 使用 **Create a merge commit**（不使用 Squash and merge / Rebase and merge）。合并完成以 PR 的 `Merged` 状态、merge commit 进入 `main` 的历史且包含两个 parent 为准（历史 squash 提交不重写）。核验与模块分支同步见 [GitHub 协作流程 §6.1](github-mcp-workflow.md#61-分支与提交)。
- 合并后 `main` 立即触发完整 CI；失败则回滚或负责人立即修复（S0/S1 需记录事故说明）。

### 6.3 豁免流程

1. 填写豁免记录：缺陷编号/门禁项、原因、影响与风险、临时替代控制、责任人、截止日期、批准人（验收角色 + 相关 owner）。
2. **安全/权限/审计/密钥/数据隔离/数据迁移安全类不允许豁免**；其他仅 S2/S3 可豁免，且发布清单注明。
3. 豁免项进入追踪清单，到期必须修复并复测；未关闭的 S1/S0 到期自动升级阻断下一次发布。

---

## 7. 发布 / 演示验收检查表（G5 用）

- [ ] 版本/提交号确认；`main` 最新 CI 全绿；无未关闭 S0/S1/S2 豁免过期。
- [ ] Compose 配置与 `.env.example` 检查；生产/演示环境密钥、数据库密码、`ASTRA_JWT_SECRET`、`ASTRA_LLM_KEY_SECRET` 已替换默认值；`.env` 不入 git。
- [ ] Flyway 迁移成功；样例数据按需导入（仅演示/测试环境）；管理员/测试账号可用；演示前修改默认密码策略记录。
- [ ] 模型配置已由管理员配置真实 OpenAI 兼容 `base_url/model/api_key`（Key 显示掩码、连通性测试通过）；如无真实 Key，明确降级/演示预案，但不伪造通过。
- [ ] Docker Compose 服务 healthy；前端深链刷新/SSE（聊天 + Agent 审批等待）通过 Nginx 正常。
- [ ] 核心演示脚本（UC-01～UC-08）预演通过并留存记录/截图；登录、消息、工作台回复、Agent 显式引用 分析、审批确认/取消、管理员审计可见。
- [ ] 日志/监控/审计检查；备份/重置方案明确；回滚方案（镜像/提交/迁移）明确。
- [ ] 验收角色、模块 owner、前端负责人签核；遗留问题与豁免清单归档。

---

## 8. 职责与签核

| 角色 | 门禁职责 | 签署产物 |
|---|---|---|
| 模块 owner（core/workbench/agent/前端） | 完成对应实现与测试；自检 PR 清单；提供验证命令/截图/迁移/契约证据 | PR 检查表、里程碑交付说明 |
| 验收与合并角色 | 审核门禁清单与证据；运行/抽查 E2E、安全、迁移、契约检查；把关合并；维护缺陷/豁免/验收记录 | 门禁放行记录、缺陷/豁免台账、最终验收报告；GitHub MCP 主动处理 PR/Issue/合并/main 管理的规则见 `docs/github-mcp-workflow.md` |
| 全体评审（G0） | 评审需求/领域/UI/DB/OpenAPI/技术/约束/门禁并签字确认默认决策 | 评审记录（PR comment/会议纪要/文档签字） |

### PR 自检清单（模板，提交 PR 时复制并勾选）

```
- [ ] 关联需求/规则：FR-___ / BR-___ / UC-___
- [ ] 涉及模块与文档更新：docs/openapi.yaml / api-design.md / database-design.md / ui-design.md / design-tokens.json / technical-design.md（如涉及）
- [ ] 无未授权的 prototype/ 变更（单独替换须说明用户授权、来源与校验）；未复制静态稿代码/样式到正式工程；未新增未审批依赖
- [ ] 后端按 §5 开启容器验证通过（单测/ArchUnit/集成）；新增迁移可在空库执行
- [ ] 前端：npm run lint / typecheck / test:unit / build 通过；关键页面状态与文案符合 ui-design；附截图/录屏
- [ ] 契约：接口与 docs/openapi.yaml 一致；SSE 事件类型/payload 符合 api-design.md
- [ ] 安全/权限：服务端校验；无密钥/正文/私有推理泄露；审计完整；幂等/审批规则覆盖
- [ ] 测试：新增/修改测试覆盖变更；未跳过测试（如有写明原因/批准）
- [ ] 风险/回滚/豁免（如有）说明
```

---

## 9. 基线核验记录

### Iter 3 实施与公共集成（第 8 步已启动）

- [Core #61](https://github.com/zxyzsszws/Astra-Ultra/pull/61) 已交付 C1/C2，合并提交 `40b20bb` 的[主干三项 CI](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/53087747877) 通过。C005 分页验证不能代替 #32 全文归并。
- 公共基线使用 V3、独立快照及应用预算配置。复验见 §5，容器模式执行 DatabaseSmokeTest，分别检查空库、V2 历史审批升级、独立建库快照。上线和回退按 [数据库设计 §3.3.1](database-design.md) 排空旧写入，保留批准值。
- [Agent #62](https://github.com/zxyzsszws/Astra-Ultra/pull/62) 需对接 W1/W2 的真实查询与概览后复验。F1～F4 和 W1/W2 按[分工](parallel-development.md)交付。§4.0、UC-01～08、#32 和 #38 仍待联调，不据公共 CI 放行。

### 2027-01-01 · Iter 3 设计交接（历史）

用户确认 Q1～Q40、T1～T22。[图 04～06](https://github.com/zxyzsszws/Astra-Ultra/pull/49) 已单独合入。现行需求、OpenAPI 0.3 和设计 token 为实施目标；现有业务实现仍是上一轮基线。任务见[十项分工](parallel-development.md)，#32、#38 保持开放至真实验收。实施前等待用户开启第 8 步，公共迁移及运行配置尚未执行。§4.0 无已通过项，历史勾选不替代本轮复验。

### 2026-12-31 · P0 交接摘要

- **已合入**：`main` 的 `9434bb3` 覆盖 UC-01～08 的登录、消息、通讯录、工作台、Agent 与系统管理，以及 ITER 2 修复。业务首页为工作台，Agent 使用统一弹窗。
- **仍开放**：[缺陷 #32](https://github.com/zxyzsszws/Astra-Ultra/issues/32) 长会话摘要跨页覆盖；[变更请求 #38](https://github.com/zxyzsszws/Astra-Ultra/issues/38) 在 Agent 中选择事件和消息。均未计入已完成范围。
- **验收**：本次仅归档已合入成果，保留原验收勾选。G0 签署链接待补，G1～G4 按 §2 核对放行证据，G5 整体验收待完成。发布前仍须核验默认 Skill 和浏览器创建问题单流程。
- **按需追溯**：[P0 交付与验证索引](archive/p0/README.md) · [早期工程及样例库核验](archive/p0/baseline.md)。日常任务按现行需求、契约和门禁执行。
