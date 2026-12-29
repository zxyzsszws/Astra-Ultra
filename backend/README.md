# Astra Backend（Maven 多模块骨架）

依据 `docs/domain-model.md`、`docs/technical-design.md` 创建；公共接口、测试、迁移和安全基线已提供。见 [并行开发指南](../docs/parallel-development.md)。

## 模块

| 模块 | 职责 | 允许依赖 |
|---|---|---|
| `astra-common` | 统一响应/错误码/CurrentUser/公共工具 | 无 |
| `astra-core` | 认证/账号/部门/通讯录、会话/消息、审计服务 | common |
| `astra-workbench` | 事件/证据/问题单/任务/个人待办领域 + 工作台读模型/答复编排 | core、common |
| `astra-agent` | Agent Harness、Tool 注册与审批、Skill、模型配置、SSE | core、workbench、common |
| `astra-app` | Spring Boot 启动装配、安全、全局异常、配置、Flyway、部署入口 | 全部 |

依赖方向必须保持单向：`app → agent/workbench/core`、`agent → workbench/core`、`workbench → core`、`core → common`。

## 开发前

1. 阅读 `AGENTS.md` 与 `docs/` 下需求/领域/数据库/技术方案/OpenAPI 文档；
2. 启动 MySQL 8 + Redis（或按 `docs/technical-design.md` 的 Docker Compose 方案）；
3. 创建空库，设置 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD` 和 Redis 环境变量。密钥经环境注入，禁止将开发默认值用于部署。不要先执行会删除表的 01_schema.sql。
4. 在 backend 下使用 Maven 3.9+ 和 JDK 17 运行以下命令。

```powershell
mvn -B verify
java -jar astra-app/target/astra-app-0.1.0-SNAPSHOT.jar
```

首次启动 Flyway 自动建表。用 GET /actuator/health 检查，样例按 [数据库说明](../database/README.md) 导入。M0 仅放行健康检查和登录路径，JWT 及登录业务在 M1 交付。使用 Docker 时按 CI 运行 `mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify`，额外验证空库迁移、再次迁移、seed、Redis 和完整 Spring 应用健康状态。普通 `mvn -B verify` 默认不执行容器测试，不能作为 G1 集成通过证据。部署和完整验收见[根目录说明](../README.md)。
