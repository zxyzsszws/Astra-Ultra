# #16 浏览器联调记录

2026-12-30，PR #10，前端产品代码 `d044d33`，已包含 `main@3fc673a` 的 Workbench #24 和 Agent #6。Chrome 在 1440×900、1024×900 下访问 Vite，由 Vite 代理到 Spring Boot `prod` 与独立 MySQL 8.4.6。使用合成账号与消息，未接入 Nginx 和 Redis。下表链接为原始视口截图，文件名标明尺寸。

| 阶段 | 结果与依据 | 1440×900 | 1024×900 |
| --- | --- | --- | --- |
| M0 | 通过。登录后刷新恢复。停用后，旧会话访问 `/api/auth/me` 与再次登录均收到 401 和 `AUTH_ACCOUNT_DISABLED`。浏览器清除会话令牌，显示停用提示。 | [刷新恢复](1440x900-chat-refresh-recovered.jpg) · [停用登录](1440x900-chat-disabled-login.jpg) | [清理旧会话](1024x900-chat-disabled-session.jpg) |
| M1 | 通过。首个 POST 在 Spring 成功提交后丢弃响应，点击重试。两次 POST 携带相同的非空幂等键，按本轮唯一消息标记查询，页面和数据库各 1 条。原流 200，切换会话后真实 SSE 返回 403，随后 4.2 秒无新流请求。 | 同项通过 | [丢失响应](1024x900-chat-response-lost.jpg) · [重试](1024x900-chat-network-retry.jpg) · [无权限](1024x900-chat-sse-forbidden.jpg) |
| M2 | 通过。从会话相关事项到事件，点击来源并核对锚点。引用证据提交答复，问题 7、8 各新增 1 条绑定答复并变为 `REPLIED`。任务 31、32 的个人待办刷新后与数据库一致，重启后端后再次刷新仍可见。 | [来源](1440x900-workbench-source-message.jpg) · [待办](1440x900-workbench-todo-after-refresh.jpg) | [答复](1024x900-workbench-bound-reply.jpg) |
| M3 | 通过。只有模型上游使用本地 Stub LLM。真实 Agent 经浏览器确认、拒绝与停止，另由浏览器重放同一确认请求、取消待审批运行。写入计数见下表。 | [待审批](1440x900-agent-pending.jpg) · [停止](1440x900-agent-stop.jpg) | [确认](1024x900-agent-confirm.jpg) · [拒绝](1024x900-agent-reject.jpg) |
| M4 | **基线失败，候选版本通过**。在 `3fc673a` 上，1440 管理员登录后用户和审计列表均为 404，后续写入未执行。在独立 Core [#26](https://github.com/zxyzsszws/Astra-Ultra/pull/26) 快照 `d768665` 上，双尺寸通过账号搜索、状态和角色筛选、停用再启用、角色往返切换。每轮数据库新增 4 条对应记录。审计时间、操作人、关键词、类型、翻页、每页条数与详情抽查通过。 | [用户](1440x900-admin-users.jpg) · [审计翻页](1440x900-admin-page-two.jpg) | [审计筛选](1024x900-admin-audit.jpg) |

## Agent 写入核对

| 场景 | 1440 运行 ID | 1024 运行 ID | 真实后端结果 |
| --- | --- | --- | --- |
| 确认并重放 | 1 | 5 | 待审批时任务数不变，确认及重放均为 HTTP 200。两轮任务数依次为 2→3→3、3→4→4，新增任务分别为 33、34。 |
| 拒绝 | 2 | 6 | 工具状态 `REJECTED`，任务新增 0。 |
| 待审批时取消 | 3 | 7 | 审批卡只提供确认和拒绝。使用浏览器当前会话调用取消接口，运行与工具均为 `CANCELLED`，任务新增 0。 |
| 生成中停止 | 4 | 8 | 点击停止，等待 4.5 秒覆盖模型的 4 秒延时，状态仍为 `CANCELLED`，任务新增 0。 |

上述流程问题单数量始终不变。实测写工具为 `create_task`，未执行创建问题单或外部模型推理。拒绝与取消保留运行记录，未新增业务数据。#26 未并入本分支，须在其合入后的公共基线复验 M4。

## 复现

1. 仅使用本机一次性空库 `127.0.0.1:13316/astra_live`。运行 Spring prod，绑定 `127.0.0.1:8080`，配置独立 JWT 与模型加密密钥，禁用 Redis 健康检查，由 Flyway 迁移。前端与后端必须指向同一隔离环境。脚本会插入合成数据、短暂变更合成用户身份并配置本地模型。
2. 在 `frontend/` 运行 `npm ci`。分别启动 `node scripts/live/llm.mjs` 和 `node --dns-result-order=ipv4first node_modules/vite/bin/vite.js --host 127.0.0.1 --port 14173 --strictPort`。需要本机 Chrome、mysql 客户端和带 bcrypt 的 Python。
3. 在测试进程环境中设置 `ASTRA_LIVE_ISOLATED=1`、独立库 root 的 `MYSQL_PWD`、随机合成账号密码 `ASTRA_LIVE_PASSWORD` 和忽略跟踪的输出目录 `ASTRA_EVIDENCE_DIR`。同一库使用相同密码。脚本仅在空用户表初始化，两个宽度各占一套问题与待办。重跑工作台请换全新隔离库。
4. 依次执行 `node scripts/live/run.mjs 1440` 和 `node scripts/live/run.mjs 1024`。M4 需具备管理接口的后端，另行运行 `node scripts/live/run.mjs 1440 admin` 与 `node scripts/live/run.mjs 1024 admin`。结束后停用临时服务并销毁一次性库和凭据。

常规回归单列。干净快照 `npm ci`、`node scripts/tokens.mjs --check`、`npm run verify`（契约、ESLint、237 项单测、类型检查及构建）与 `npm run test:e2e -- --workers=3`（36 项）通过。常规浏览器业务用例使用测试替身，不能替代以上真实服务联调。
