# 四线并行开发指南

适用于 M0 公共基线评审和后续迭代。进度与放行以 [验收门禁](acceptance-gates.md) 为准，分支与评审按 [协作流程](github-mcp-workflow.md)。接续已有工作时先查 [交接摘要](acceptance-gates.md#9-基线核验记录)，下文的首次接入步骤仅适用于初始搭建。

## #69 / #72 第四轮冻结后的分工

- 公共设计与 OpenAPI 0.4.1 先合入，再从最新 main 同步各模块分支。以关联迭代任务为准。全前端遵守[视觉门禁](acceptance-gates.md#visual-gate)，逐状态对照已确认的 45 张 P0 图；未确认画面只做缺口分析，不由模块补设计。
- 工作台沿用可见性与答复事务，按契约省略无值可选字段、补可核验来源。详情普通发送取消，保留旧接口兼容。Core 负责 #72 账号部门组合筛选，先上线列表服务再启用部门筛选，不开放管理员业务数据。
- Agent 依[筛选规则](technical-design.md#answer-selection)与 Stub 完成选集及回放；前端验证旧/新终态、无匹配与失败、批量概览和讨论恢复。部署先升级读取端，再按[兼容约定](api-design.md#answer-items)启用输出。不得凭本节自行领取或派发任务。

## Iter 3 分工与依赖（T19～T22，历史）

下表为先前 OpenAPI 0.3 的分工记录。下方首次接入及第一轮联调示例属于早期基线。

| 编号 | 分支 | 交付与边界 | 依赖 |
|---|---|---|---|
| F1 | `dev/frontend` | 双栏外壳、路由、标签、Pinia/KeepAlive、恢复与撤权清理；管理员独立布局 | 公共契约 |
| F2 | `dev/frontend` | 消息与工作台列表、快捷筛选、多目标定位及返回、会话隔离草稿 | F1、C2、W1 |
| F3 | `dev/frontend` | 常驻 Agent、模板与选择器、运行恢复、引用卡、进度和 Skill 管理六工具 | F1、C2、W1/W2、A1/A2 |
| F4 | `dev/frontend` | 事件与独立问题、四页签、就地答复、可编辑审批；原事件级普通发送已由 #69 取消 | F1～3、W2、A1 |
| C1 | `dev/core` | 稳定消息分页公开端口及快照验证 | 公共契约 |
| C2 | `dev/core` | 消息/会话候选、原消息定位鉴权与上下文 | 公共契约 |
| W1 | `dev/workbench` | 快捷筛选、匹配 ID、事件与问题候选、通用查询公开端口 | 公共契约 |
| W2 | `dev/workbench` | 批量概览、详情聚合、问题/任务/来源定位及答复裁剪 | W1 |
| A1 | `dev/agent` | 查询工具与注册、引用语义、用户互斥、审批编辑与恢复 | W1/W2、公共迁移 |
| A2 | `dev/agent` | 稳定读取、分层摘要、预算、进度、停止与覆盖证明 | C1、A1、公共配置 |

验收负责人在实施阶段另行交付 `astra-app` 配置与迁移、建库快照及公共测试协调，不占用十个功能任务。提供方先交付公开端口；消费者可并行写测试替身，真实依赖齐备前不得启用。`query_workbench` 枚举与 Handler 同批注册。默认 Agent 使用六工具，存量 Skill 不扩权。

**公开端口约定**（Java 内部，保留原方法）：C1 提供 `visiblePage(actor, conversationId, fromInclusive, toExclusive, cursor, limit)`，返回 `items/nextCursor/hasMore`，末页游标为空。W1 提供 `queryWorkbench(actor, criteria)`，按类型、分类、快捷条件、关键词及分页返回授权事实与引用；W2 提供 `eventOverviews(actor, eventIds)`，按 OpenAPI `EventOverview` 裁剪。新增能力用独立端口或兼容扩展，不能破坏旧调用或给生产环境加绕过权限的默认实现。详见[技术方案 §4.5](technical-design.md)。

## 开始顺序

1. 验收负责人通过公共 PR 分批交付契约与工程基线。普通及公共 PR 均无需人工批准。验收负责人核对最新提交的三项 CI、讨论和阻断缺陷后合并。共享账号的验收决定记在 PR 评论中，关联 Issue 只跟踪任务。具体见[协作流程 §4.3](github-mcp-workflow.md)和[验收门禁 §6.2](acceptance-gates.md)。
2. 基线合入 main 后，四组各自在自己的克隆或工作树执行下方命令。先确认工作区干净；不要共用同一目录切分支。禁止把验收分支逐文件复制到四条开发分支。
3. G0 签字后并行完成各自的 M0 测试与接线准备。通过 G1 后按迭代任务并行开发，按 M1 至 M4 分批联调验收。使用各自的测试库和 Redis 命名空间；同机多实例分别配置端口。

```powershell
git fetch origin
git switch dev/workbench  # 换成下表自己的分支
git merge origin/main
```

| 分支 | 第一批交付 | 可以先替代的依赖 | 联调检查 |
|---|---|---|---|
| `dev/frontend` | 从 generated.d.ts 取 operations 与 components 类型，构造成功、空、403、409、断线样例 | 测试中用 satisfies 校验样例，按 operationId 替换 API 调用 | M1 登录/外壳/消息/通讯录 → M2 工作台及会话相关事项 → M3 常驻 Agent 及 Skill/模型配置 → M4 账号与审计 |
| `dev/core` | 认证、当前用户、目录、会话权限与消息读写、审计六个公开接口；管理员账号与审计查询也归 core | 测试账号和消息取 seed | U008 登录、成员可读、非成员拒绝、重复发送、提交后通知、增量补拉 |
| `dev/workbench` | 权限裁剪、计数与详情、会话相关问题、答复事务、待办；先给 Agent 读写端口测试数据 | 在 src/test 中替换 core.api，禁止查询对方表 | 同文不同问题不误绑、回滚无通知、独立问题和隐藏证据、待办归属 |
| `dev/agent` | 会话、Run、事件回放、审批状态机、6 个工具；管理端 Skill 和模型接口 | Stub LLM 和 core.api、workbench.api 测试替身 | 断线恢复审批、双击只执行一次、过期不写、角色变更后二次校验 |

## 共用文件和变更

- core 负责人维护 astra-common、core.api，负责 app 的安全链、请求 ID、异常处理技术方案；workbench 负责人维护 workbench.api。前端维护生成与校验工具。各接口提供方提出字段和样例，core 负责人汇总 OpenAPI 技术修改，验收负责人裁决冲突并组织合入。
- 验收负责人维护父 POM、app 装配与配置、CI、部署、迁移编号和 seed。公共文件的改动由验收分支集中提交，模块分支按授权范围修改。新需求或越界先提 [CR]，批准后用迭代任务交付。涉及契约先合公共 PR，再同步各分支。迁移按合入顺序分配下一个空闲 V 号，禁止改历史脚本。
- HTTP、SSE 以 [OpenAPI](openapi.yaml) 为准。改字段同步 api-design、对应 UI/领域说明、Java 枚举与测试。前端运行 `npm run api:generate`，连同 generated.d.ts 提交；禁止手改生成文件。CI 检查类型漂移和 Java 枚举，但不能代替真实 Controller 响应测试。
- 新业务组件依赖尚未交付的 Bean 时，先在模块测试用构造器注入替身。真实实现未合并前不要把缺失依赖的装配合入 main。不得注册放行权限或自动审批的生产兜底 Bean。示例见 [ContractTest](../backend/astra-app/src/test/java/com/astra/app/ContractTest.java)。

## Java 接口边界

签名和嵌套 record 直接取 [core.api](../backend/astra-core/src/main/java/com/astra/core/api) 和 [workbench.api](../backend/astra-workbench/src/main/java/com/astra/workbench/api)。公共返回、错误与身份见 [common](../backend/astra-common/src/main/java/com/astra/common)。

| 提供方 | 使用约定 |
|---|---|
| CurrentUserProvider | 请求内 requireCurrent；校验过的 JWT 主体或持久化 Run 所有人用 requireActive 重新加载。异步线程不可依赖原请求上下文。 |
| UserDirectoryQuery、ConversationQuery | 批量用户资料用于显示，指派调用 requireActiveBusinessUser。读写会话分别校验。管理员不进入业务会话。 |
| MessageQuery | findVisible 仅返回可见子集，聚合先裁剪再计算；写入须核对全部来源。visibleMessages 的 from/to 可空，limit 1 到 100。 |
| MessageCommand、AuditService | 发送和审计加入调用者事务，工作台编排问题关联。重放与冲突规则见 [技术方案 §3.4](technical-design.md)。Agent 无代发工具。 |
| WorkbenchQueryService | 解析 EVENT、QUESTION，向 Agent 提供裁剪后的事实，证据正文再用 MessageQuery 读取。 |
| QuestionCommandService、TaskCommandService | 只在用户本人确认后，由 Agent 在同一事务领取调用并执行。提问人、创建人取 actor。问题 eventId、assigneeId 可空；任务 eventId 必填，ownerId 可空，dueText 无期限用空串。来源列表非 null，按权限复核。 |

单项失败抛 BusinessException，未登录 401，角色拒绝 403，目标不存在或不可见 404，参数无效 400，幂等冲突 409。集合无结果用空集合。服务端对每个入口校验身份、角色与数据范围，不能依靠前端或模型。requestId 取请求属性或 MDC 的同名字段，必须显式传入异步任务。

## 第一轮联调

- 使用独立测试库导入 [样例](../database/README.md)。以 U008、会话 4、来源消息 803、事件 2（YS-1102）、问题 20（Q-101）验证。先检查成员资格和可见性。准备另一个非成员与管理员做拒绝测试。
- 聊天与相关问题由前端并行拉取。普通消息不带 questionId。工作台答复用相同键重试，检查 message.id 一致、仅一条关联、状态 REPLIED；再换问题或冒用同键改正文，期望 409。审计只存编号与脱敏摘要。
- 从事件详情传 EVENT 和数字 id，生成任务时先拒绝，再开一次运行确认，重放同一批 seq 不得重复渲染或执行。禁用账号后再尝试确认，验证无写入。
- 提交前在 backend 执行 `mvn -B verify`，有 Docker 时用 `mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify`；frontend 用 `npm ci` 和 `npm run verify`。PR 附实际结果、未跑项和原因。
