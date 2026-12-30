# Astra 数据库脚本（步骤 4）

> 对应设计文档：`docs/database-design.md`；表结构以 `01_schema.sql` 为准。

## 文件

| 文件 | 说明 |
|---|---|
| `01_schema.sql` | MySQL 8.0.16+ 建库建表 DDL（库名 `astra`；24 张表；模块前缀 `iam_*/chat_*/audit_*/wb_*/agent_*`） |
| `02_seed_sample.sql` | 样例数据（由 `prototype/chat-data.js`、`prototype/A/events.js` 与原型种子状态转换） |

## 导入（仅开发/测试）

先创建空库并按 [后端说明](../backend/README.md) 启动应用执行 Flyway，再从仓库根目录连接指定测试库导入一次。下例库名 astra_test，须与应用连接一致。

```powershell
mysql --default-character-set=utf8mb4 -u root -p astra_test --execute="source database/02_seed_sample.sql"
```

seed 不切换数据库。脚本在导入期间关闭外键检查，重复执行会因主键冲突报错。请在独立新库复测。01_schema.sql 仅供脱离应用的设计验证，会删除同名表且不创建 Flyway 历史；不得对项目运行库执行。非空无历史的旧库先保留备份，另建新库。

使用仓库根目录 [Compose 一键启动](../README.md) 时，无需手动执行上述命令：`db-seed` 一次性服务会在 backend 健康检查通过（Flyway 完成）后自动导入本样例数据；`iam_user` 已有数据时会跳过，`ASTRA_SEED_SAMPLE=false` 可关闭。该行为仅用于本地演示/测试，重置需先确认后执行 `docker compose down -v` 再启动。

## 样例数据概览

- 账号 21 个：`U001`~`U020`（业务用户）+ `SA01`（内置系统管理员，`角色=ADMIN`，`平台运维`）
- 默认密码：`Astra@2026`（BCrypt，`$2b$` 哈希；Spring Security `BCryptPasswordEncoder` 可直接校验）
- 部门 6 个、会话 16 个、成员 86 条、消息 10,000 条、@ 提及 825 条
- 事件 43 个、证据 324 条、问题单 33 个（事件目录 19 + 种子 14）、任务 27 个
- Skill 3 个、样例审计 5 条、模型配置 1 条
- `agent_model_config.api_key_encrypted` 为 **占位密文**，调用模型前必须通过服务端重新配置/加密覆盖

## 注意事项

1. `prototype/` 是只读参考，本目录 SQL 是设计基线与样例转换产物；正式 Flyway 迁移脚本统一放在 `backend/astra-app/src/main/resources/db/migration/`（`V{n}__{description}.sql`），后续调整表结构请新增迁移文件并同步更新 `docs/database-design.md` 与本目录基线/样例，不要回改原型。
2. 样例数据剔除原型已确认不用的功能/模拟数据（工单、跨部门授权、身份切换、模拟状态等）。
3. 样例问题答复中无 `mid` 的 8 条模拟回复不伪造消息，仅保留问题单与状态（详见 `docs/database-design.md` §7.2）。
4. 有 Docker 时可以直接运行后端 README 中的容器测试，自动使用独立 MySQL 实例。
