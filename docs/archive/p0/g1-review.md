# G1 工程基线验收报告

2026-12-29，验收分支 `chore/acceptance-g1`，公共基线 [b2a6d77](https://github.com/zxyzsszws/Astra-Ultra/commit/b2a6d776b0ab260b6878424b258e4ff9d22bca2f)。本次 GitHub MCP 核查只读。

**公共基线 CI 已通过，G1 待前端 M0 交付。** [PR #11](https://github.com/zxyzsszws/Astra-Ultra/pull/11) 的 `1a0f3e7` 已通过 backend、frontend、compose。main 保护已启用，PR 无需人工批准。详见[当时的门禁核验记录](baseline.md)。下表保留首次本地测试和原 main 的历史结果，后续提交仍要核对各自的 CI。

## 远端验证前的本地测试证据

完整执行步骤见 [README](../../../README.md)。本地 Windows 使用 Maven 3.9.4、JDK 21.0.8 编译到 Java 17、Node 24.12、Edge。部分 npm 包对 Node 版本有警告，复验使用 24.15+。CI 目标为 JDK 17、Node 24 和 Linux 容器。

| 核验 | 实测结果 | 结论与边界 |
|---|---|---|
| GitHub Actions | [原 main 后端失败](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/52264448683/job/161625963467)，Docker 返回 400，客户端 API 1.32 低于最低 1.40。actionlint 1.7.12 检查修改后的工作流通过 | 采用 Core 的 `-Dapi.version=1.43`，保留 `-Dastra.containers=true`。CI 新增 Surefire 报告检查，容器测试缺失、跳过或失败均不通过 |
| 协议复核 | 从本项目 Testcontainers 1.19.8 调用 `DockerClientProviderStrategy.getClientForConfig(...).infoCmd()`，本地受控 HTTP 端点观察到默认 `/v1.32/info`、加参数后 `/v1.43/info` | 确认版本切换。受控端点没有创建容器，仍需真实 Engine 验证 |
| Maven | `mvn -B verify` 共 6 项，5 通过、1 条件跳过。启用容器和 1.43 后为 5 通过、1 错误、0 跳过。`DatabaseSmokeTest` 启动 MySQL 时报告 `Could not find a valid Docker environment` | 完整门禁失败。本机无可用 Docker Engine。扩展后的集成用例要求 MySQL、重复迁移、seed、Redis 和应用真实 HTTP 健康检查 |
| 数据与启动 | 独立空库 MySQL 8.0.43、Redis 7.4.11，prod 配置、非 root 应用账号。Flyway V1/V2 成功，导入样例后 10,000 条消息、24 张业务表加历史表。重启报告 `No migration necessary`，两次健康检查均 200 UP | 初测 Redis 离线超过 4 秒。设置连接与命令超时各 2 秒，复测返回 503 DOWN。模拟故障仅停止临时实例 |
| 部署 | Compose v2.39.4 验证默认配置和 dev 叠加配置，缺少凭据时拒绝启动配置，初始化脚本拒绝覆盖已有文件 | 已提供双 Dockerfile、四服务健康依赖和 Nginx。镜像构建、容器网络与四服务 healthy 尚未实跑 |
| Nginx | Windows Nginx 1.27.5 替换监听端口、上游地址和静态根目录后 `nginx -t` 通过。受控上游收到客户端首帧确认后才发第二帧。聊天与 Agent 两条流首帧分别为 62、78 ms，查询串保留 | 证实代理未等响应结束才转发。已登录真实业务推流和重连留待 G2/G4 |
| 前端 | `npm ci` 与 `npm run verify` 通过，41 个操作、107 个 schema、374 处引用、ESLint、2 项 Vitest、类型和构建。Playwright 在 preview 通过 2 项，本机 Nginx + 真应用通过 3 项 | 1440×900、1024×900 直接访问并刷新 `/login`。外部健康路径 404，匿名访问个人信息、聊天流和 Agent 流均 401，含错误码和 requestId。未验真实登录 |
| 契约 | [#5](https://github.com/zxyzsszws/Astra-Ultra/issues/5) 已在领域模型和数据库设计中对齐。主动拒绝为 REJECTED/REJECTED，待审批时过期或取消 Run 为 REJECTED/CANCELLED | 表名为 `agent_tool_call` 和 `agent_tool_approval`，保留事件名 `tool_call`。未改 OpenAPI、DDL、历史迁移、业务实现或 prototype |

## 模块分支与 G1 余项

以下计数以远端 main 为参照，先列分支独有提交数。四组均未包含本地 G1 补丁。远端分支信息无法反映成员未提交的工作。

| 分支 | SHA | 领先 / 落后 | 独立快照实测与后续动作 |
|---|---|---|---|
| dev/frontend | `3476006` | 4 / 0 | token 检查及 verify 通过，67 项单测。M0 起点 `fa7585a` 加公共测试配置后通过 32 项单测、两个尺寸的 preview 冒烟。交付 M0 截图与路由、token 证据，单列 M1/M2 范围 |
| dev/core | `8a3f6d3` | 2 / 0 | 7 项模块测试与 5 项应用测试通过，容器项条件跳过。提交 M0 评审并登记生产服务可用时间，当前仅新增测试与说明 |
| dev/workbench | `36d9561` | 0 / 4 | 先保存本地工作并同步 main。未见分支独有提交，待提交 API 样例、权限边界及测试证据 |
| dev/agent | `d940e8c` | 1 / 0 | 44 项模块测试与 5 项应用测试通过，容器项条件跳过。真实启动失败。列出上游依赖并分开提交 G1 工程证据与 G4 业务证据 |

本地提交 `556501b` 后用 `git merge-tree --write-tree` 逐条与四个远端模块快照预检，均返回 0，无文本冲突。未改模块分支，运行时兼容仍需单独验证。

前端已开 [草稿 PR #10](https://github.com/zxyzsszws/Astra-Ultra/pull/10)，提交仍为 `3476006`。前端检查通过，[后端检查失败](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/52427588651/job/162178820660)，未归因。保持草稿，公共补丁合入后同步并复跑。前端分支已包含多阶段提交。按固定分支规则，从 `dev/frontend` 开的 PR 会包含全部差异。先评审 M0 快照，评审全部待合入差异后才能合并。需单独合入 M0 时，由负责人先确认分批方案，保留现有提交历史。

## PR #6 评审草稿

建议 **Request changes**，未向 GitHub 提交评审。[PR #6](https://github.com/zxyzsszws/Astra-Ultra/pull/6) 涉及 astra-agent 内 109 个文件。前端 CI 通过，[后端 CI](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/52321331318/job/161816570309) 在解析 Spring Boot 3.3.5 父 POM 时失败。该次 CI 未验证启动。本机已用缓存完成打包，随后以独立数据库实测启动。

1. **S0，启动失败已复现。** 在确认基线可以启动的同一套 MySQL、Redis 和 prod 配置下，PR 的 JAR 退出码为 1，`AgentApprovalService` 构造器参数 4 缺失 `com.astra.core.api.AuditService`。静态检查另有 Core 的 CurrentUserProvider、ConversationQuery、MessageQuery、UserDirectoryQuery 和 Workbench 的 WorkbenchQueryService、QuestionCommandService、TaskCommandService 依赖。逐项核实生产实现，再跑完整上下文和健康检查。禁止以生产空实现或关闭鉴权换取启动。
2. **S1 风险，批准后中断无法正常重试。** [AgentApprovalService:89–132](https://github.com/zxyzsszws/Astra-Ultra/blob/d940e8c82dab25320b4cd49367fff36aa7994b21/backend/astra-agent/src/main/java/com/astra/agent/approval/AgentApprovalService.java#L89-L132) 先落决定，再更新工具、记审计、调用执行器。当前未见将决定与工具状态、审计一起提交的事务边界。审计抛错等中断会留下 APPROVED，同向重试直接返回已处理。拒绝和过期也有分步更新。要求以短事务落决定与状态，提交后可靠执行或恢复，验证每个中断点只产生一次业务结果。
3. **S1 风险，确认与取消竞争。** [AgentChatService:296–326](https://github.com/zxyzsszws/Astra-Ultra/blob/d940e8c82dab25320b4cd49367fff36aa7994b21/backend/astra-agent/src/main/java/com/astra/agent/runtime/AgentChatService.java#L296-L326) 使用 Run 锁，确认使用审批锁。取消路径未检查两次条件更新的返回值就记录拒绝轨迹和审计。并发获批后可能出现相反记录。要求统一数据库并发控制，更新失败时重读并停止错误事件，补确认、过期、取消并发测试。
4. **S1 风险，终态更新失败仍可提交。** [ApprovedToolExecutor:106–138](https://github.com/zxyzsszws/Astra-Ultra/blob/d940e8c82dab25320b4cd49367fff36aa7994b21/backend/astra-agent/src/main/java/com/astra/agent/approval/ApprovedToolExecutor.java#L106-L138) 有新事务和执行前条件更新，但第 133 行忽略 EXECUTING → SUCCEEDED 的更新结果。要求失败时回滚业务写入，验证工作台命令参与同一事务并覆盖审计失败和终态冲突。
5. **权限已有防线，真实链路待验。** Controller 从 CurrentUserProvider 取身份，流式端点检查 Run 归属，审批服务校验审批人与 Run 所有人并重新读取账号，执行器再次校验业务身份。已有同向重试和反向冲突分支。需补真实 JWT、停用与权限撤回、管理员隔离、他人审批、看不到的工作台对象与直接 API 请求验证。第 2～4 项来自代码审查，未宣称并发故障已实测。

以上 S0/S1 阻断 #6，不能据此认定 main 已存在同一缺陷。G1 不要求提前交付完整 Agent 业务。

## GitHub 交付与后续事项

1. 归档 G0 签署证据。已推送 `chore/acceptance-g1` 并开公共 PR，关联 #5 与 [#9](https://github.com/zxyzsszws/Astra-Ultra/issues/9)。#9 的浏览器依赖、锁文件、失败截图和两种尺寸的基础检查已覆盖，业务用例交前端继续。另行裁决 [#7](https://github.com/zxyzsszws/Astra-Ultra/issues/7) 停用账号错误标识和 [#8](https://github.com/zxyzsszws/Astra-Ultra/issues/8) 管理员 403 响应，暂不改变契约。
2. 在 `main` 上要求 PR、最新分支、已解决讨论和三个必需检查（`backend`、`frontend`、`compose`）。普通与公共 PR 的必需批准数均为 0。保护规则对管理员生效，禁止强推或删除。复核容器测试执行数、迁移、四服务健康及部署浏览器结果。
3. 按 [GitHub 分支保护说明](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches/about-protected-branches) 核对仓库可见性、套餐、管理员或规则管理权限。个人账号要有实际仓库权限。读检查只需相应读取权限，按操作单独授予 Contents 写入用于推分支，Workflows 写入用于修改工作流，Pull requests 写入用于 PR 与评审，Issues 写入用于派单，Actions 写入仅在需重跑时授予。通过 API 修改保护需 Administration 写入。参见 [权限对照](https://docs.github.com/en/rest/authentication/permissions-required-for-fine-grained-personal-access-tokens) 与 [保护接口](https://docs.github.com/en/rest/branches/branch-protection)。不要给日常模块令牌管理员权限。
4. 经确认再发布 [四份 ITER 1 草稿](iter-1-drafts.md) 和 #6 评审。合并公共 PR 前核对 CI 和阻断项。合并后复验 main，四组按 [同步步骤](../../parallel-development.md) 合入新基线，逐组核对 SHA 和证据。条件满足后由验收人更新门禁并决定是否进入下一里程碑。
