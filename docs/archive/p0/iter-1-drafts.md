# ITER 1 任务草稿

以下四份按 [迭代模板](../../../.github/ISSUE_TEMPLATE/iteration_task.md) 拆分，尚未发布。发布时为每份任务保留共同交付要求。优先级 P0，截止节点为 G1 复验前，具体日期待排期。G1 只验工程与接线准备，UC 编号用于追踪后续联调。当前业务成果留在各自分支。

## 共同交付要求

- 工作区有改动先由成员保存。公共 PR 合入后，在自己的固定分支合并 `origin/main`，记录基线 SHA、模块 SHA 与 `git rev-list --left-right --count origin/main...HEAD` 结果，左边须为 0。
- 仅改所属模块。禁止改 prototype、历史迁移、其他组实现或生产环境假服务。依赖和公共接口变动先提 CR，获批后更新相应契约、类型与说明。本轮四项本身均无需新增迁移。
- 在模块 README 或 PR 列出运行步骤、实际结果、未执行项、失败原因和阻塞人。执行[门禁 §5](../../acceptance-gates.md)对应命令。PR 的 backend、frontend、compose 均须通过。容器测试必须实际执行。
- 从固定分支向 main 发 PR，正文引用 `Refs #<本任务号>`，证据按模板填写。模块不自行合并。验收负责人核验 CI 与阻断项，合并后复验并关闭任务。

## [ITER 1][frontend] 分离 M0 验收证据并接入公共浏览器检查

标签 `iteration-task`、`iteration:1`、`module:frontend`。分支 `dev/frontend`。来源为 G1、#9、UC-01～03、FR-AUTH-01～03、FR-MSG-01/08。

- [ ] 以 `fa7585a` 为 M0 审查起点，列明后续消息、通讯录及相关问题提交。提交完整 token、角色路由、布局和登录页证据，修正模块 README 与现有分支功能不一致的说明。
- [ ] 复用公共 PR 的 Playwright 配置、脚本和锁文件。执行 `npm ci`、`node scripts/tokens.mjs --check`、`npm run verify`、`npm run test:e2e`。附 1440×900、1024×900 登录页直达和刷新截图，标注 preview、测试替身或真实部署。
- [ ] 标清 #7、#8 的错误码及 403 依赖。待契约批准后再同步类型。登录、会话恢复、发送重试和目录跳转在 G2 单独联调。不得用占位页面冒烟代替。
- [ ] 更新 `dev/frontend → main` 现有草稿 PR #10，逐项列明后续业务提交的验收范围，未满足合并条件时保持草稿，不强推改写历史。

## [ITER 1][core] 验证公共接口测试样例和上游依赖

标签 `iteration-task`、`iteration:1`、`module:core`。分支 `dev/core`。来源为 G1、#6、#7、#8、UC-01/02、BR-02/08/13。

- [ ] 提交当前 M0 测试与使用说明，验证身份、停用、系统管理员隔离、非成员、消息去重及审计样例。列明哪些场景仍需 G2 真实身份链验证。
- [ ] 逐项登记 `CurrentUserProvider`、`AuditService`、`ConversationQuery`、`MessageQuery`、`UserDirectoryQuery` 和工作台所需 `MessageCommand` 的实现状态、联调顺序与负责人。测试替身仅放在测试源集。
- [ ] 就 #7 的停用身份判定和 #8 的建流前拒绝响应提交方案。未经批准不修改 common、app 或 OpenAPI。验证 `mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify`，附模块和应用层报告。
- [ ] 交付 `dev/core → main`。注明 #6 启动依赖，接口测试通过不能证明存在生产 Bean。

## [ITER 1][workbench] 同步 main 并验证工作台端口

标签 `iteration-task`、`iteration:1`、`module:workbench`。分支 `dev/workbench`。来源为 G1、#6、UC-04/07、FR-WB-01～11、BR-03/04/14。

- [ ] 先保存本地成果，补齐落后的 4 个提交，公共工程 PR 合入后再次同步。对照 `workbench.api` 检查本地工作与最新签名是否冲突。
- [ ] 在测试源集提供 `WorkbenchQueryService`、`QuestionCommandService`、`TaskCommandService` 的输入输出样例，覆盖可读、不可见、失效负责人、重复请求和写失败，另列真实 Bean 的交付计划。
- [ ] 用 Core 测试替身验证权限裁剪与命令边界，禁止访问跨模块 Mapper。按 §5 跑 Maven 容器验证，附 ArchUnit 结果。真实答复事务与 Agent 写回滚列入 G3/G4 联调。
- [ ] 交付 `dev/workbench → main`。PR 注明依赖的 Core 查询、消息、审计接口与未决契约问题。

## [ITER 1][agent] 处理 PR #6 启动阻塞与审批一致性风险

标签 `iteration-task`、`iteration:1`、`module:agent`。分支 `dev/agent`。来源为 #5、#6、UC-07、FR-AGENT-06、BR-06/08。

- [ ] 对照 [PR #6 评审](g1-review.md) 登记生产依赖，给出可独立验收的 M0 测试范围。完整业务 PR 暂缓合并。上游就绪后，在真实 MySQL、Redis 下启动生产应用并提供健康检查 200，禁止向生产注入测试替身。
- [ ] 覆盖本人、他人、管理员、停用、授权被撤销场景。主动拒绝记 REJECTED/REJECTED，过期或待审批时取消 Run 记 REJECTED/CANCELLED。验证同向重试、反向 409、断线不改变审批。
- [ ] 在 #6 复审前，用真实事务测试决策后异常、确认与取消竞争、执行成功条件更新失败。断言最多一次业务写入，失败无半成品，审批、工具、审计、轨迹和 Run 终态一致。外部模型使用 Stub。
- [ ] 更新 `dev/agent → main` 的现有 PR #6，附模块测试、§5 容器测试和依赖清单。真实上游未交付时标记阻塞，G1 与 G4 证据分列。
