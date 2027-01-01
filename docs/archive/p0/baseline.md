# P0 工程基线核验记录

以下为 2026-12-28～29 的原始阶段记录，后续交付见[归档索引](README.md)。

### 2026-12-29 远端验证，G1 待前端 M0 交付

[PR #11](https://github.com/zxyzsszws/Astra-Ultra/pull/11) 的 `1a0f3e7` 已通过 [PR 工作流](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/52437757965)和[分支工作流](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/52437631762)。后续提交须重新通过全部检查。

- [后端](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/52437757965/job/162212929974)在 Docker 最低 API 1.40 的环境中实际执行 Testcontainers，6 项测试全部通过，0 跳过。Flyway 应用 V1 和 V2，重复执行未新增迁移。
- [前端](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/52437757965/job/162212929948)契约、ESLint、Vitest、类型检查、构建通过。[Compose](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/52437631762/job/162212506377) 四个服务全部 healthy，Nginx 配置有效，Playwright 部署冒烟 3 项通过。
- 已读取并确认 `main` 保护。必须走 PR，批准数为 0，三项 CI 必需，分支须最新且讨论已解决。管理员受约束，禁止强推和删除。
- 前端完整 token、布局及路由仍在 [PR #10](https://github.com/zxyzsszws/Astra-Ultra/pull/10)，交付后按本节和 §2 复验再放行。

### 2026-12-29 本地历史记录（远端验证前）

保留 G0 团队评审勾选，待归档签署记录。详见 [G1 报告与 PR #6 评审](g1-review.md) 和 [ITER 1 草稿](iter-1-drafts.md)。

- 本地 MySQL 8 + Redis 7 下应用两次启动均返回 200 UP，Redis 离线返回 503。Nginx 与浏览器验证、独立 SSE 测试已执行。
- Compose 配置校验与 Dockerfile 已就绪。保留部署项未勾选，等待真实容器栈四服务健康和 CI 证据。启用 Testcontainers 后因无 Docker 失败，未获豁免。
- main 尚未包含前端完整 token 与路由外壳。保护规则、最新提交上的三项 CI 及部署复核待办。

### 2026-12-28 历史记录

当日 G0 待团队签署，G1 尚未放行。见 [并行开发指南](../../parallel-development.md)。本次证据只覆盖公共工程基线，不代表业务用例通过。

| 核验 | 结果 | 剩余工作 |
|---|---|---|
| 契约及前端 | `npm run verify` 通过，41 操作、107 schemas、374 引用，ESLint、2 项 Vitest、vue-tsc、Vite 通过 | 路由/外壳/登录占位、完整 token、Playwright、后续业务响应契约测试 |
| 后端 | 本地 JDK 21 按 Java 17 目标编译，Maven verify 通过 5 项测试，含 ArchUnit、MockMvc | Docker 不可用，容器测试仅编译，待 CI 在 JDK 17 上执行 |
| MySQL | 独立 MySQL 8.0.43 空库启动，Flyway V1、V2 成功。seed 导入 21 账号、10000 消息、43 事件、33 问题、27 任务，检查 47 个外键无悬空。重复导入因主键冲突报 1062 | 不可对现有运行库执行重建脚本 |
| 启动 | 真实数据库连接下 GET /actuator/health 返回 200 UP，测试临时设置 ASTRA_REDIS_HEALTH_ENABLED=false | 默认 Redis 健康检查、Compose、Dockerfile 和 Nginx SSE 待集成验证 |
| 流程 | 新增 .github/workflows/verify.yml，已有 PR 模板 | 待远端 CI、分支保护和评审证据 |
