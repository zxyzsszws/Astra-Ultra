# PR #10 公共基线 M4 复验与 M0–M3 回归

2026-12-30（北京时间），PR #10，`dev/frontend`。实测代码 SHA **`fbc8a7d`**，公共基线 **`8cc0146`**（包含 Core PR #26，已在 `main`）。本目录的截图与日志来自同一代码 SHA；证据本身由紧随其后的 docs 提交保存。此前 `1b1bbf2` 的记录保留在 [上一轮说明](../README.md)。

## 环境

- 浏览器：本机 Chrome 159.0.8154.113；视口 1440×900、1024×900。
- 前端：Node v24.22.1，`npm ci` 后 `npm run verify` 构建，Vite 5.4.21 在 `127.0.0.1:14173`，经 `/api` 代理到 `localhost:8080`。
- 后端：公共基线 `8cc0146` 的 `backend/` 独立快照；JDK 17、Maven 3.9.16，`-DskipTests package` 仅用于启动；Spring `prod` 监听 `127.0.0.1:8080`，Flyway 从空库执行 V1/V2。
- 数据：全新隔离 MySQL 8.4.6，`127.0.0.1:13316` 的空库 `astra_live`，独立随机 root 密码；联调脚本只插入合成数据。未连接共享库、3306 或生产。
- 模型：仅模型上游使用本机 Stub LLM `127.0.0.1:18481`（模型 `astra-live-stub`）。Spring、SSE、审批、工具与数据库均真实。
- 本地未使用 Redis 与 Nginx；仅核对 Compose CI。未执行外部模型、`create_question` 或 P1。
- 本轮 fresh 数据目录及凭据只保存在本机忽略目录 `frontend/playwright-report/issue-16/main-8cc0146-20261230-182250/`，未提交。

## 真实联调结果

### M4（A1–A12，两个尺寸分别执行）

| 编号 | 结果 | 本轮实测要点与证据 |
| --- | --- | --- |
| A1 列表 | 通过 | 管理员登录后比对 `GET /api/admin/users` 的 items/page/pageSize/total/stats 与数据库；首屏 20 条、首屏与刷新一致、`stats` 仍为全量统计。见 [1440 首屏](1440x900-admin-users-list.jpg)、[1024 首屏](1024x900-admin-users-list.jpg)、[1440 API 校验](1440x900-admin-api-checks.json)。 |
| A2 检索与翻页 | 通过 | 25 条 `LIVEPG` 合成账号；账号/姓名/部门查询、`q+role/status` 组合、空结果、清空、第 1/2 页无重复无遗漏、第二页切换筛选重置到第 1 页；受控延迟首个真实响应验证旧响应不覆盖新结果。见 [1440 第二页](1440x900-admin-users-page-two.jpg)、[1024 第二页](1024x900-admin-users-page-two.jpg)、[1440 快速切换](1440x900-admin-users-quick-switch.jpg)、[1024 快速切换](1024x900-admin-users-quick-switch.jpg)、[1440 请求参数](1440x900-admin-requests.json)、[1024 请求参数](1024x900-admin-requests.json)。 |
| A3 账号启停 | 通过 | A 在 UI 停用 B：数据库 `ACTIVE→DISABLED`，B 原会话的 `/api/auth/me` 为 401 `AUTH_ACCOUNT_DISABLED`，令牌清除并跳转停用提示；停用重登仍被拒；A 再启用后 B 可登录。见 [1440 旧会话清理](1440x900-admin-disabled-session.jpg)、[1440 停用重登](1440x900-admin-disabled-login.jpg)、[1024 旧会话清理](1024x900-admin-disabled-session.jpg)、[1024 停用重登](1024x900-admin-disabled-login.jpg)。 |
| A4 角色生效 | 通过 | A 经 UI 将 B 在 `FRONTLINE↔OPS` 往返修改；B 始终使用同一原令牌请求 `/api/auth/me`，两次分别看到 `OPS` 与 `FRONTLINE`（脚本只比较令牌相等布尔值）；数据库同步且页面筛选结果正确。见脚本 `scripts/live/admin.mjs` 与 [1440 请求记录](1440x900-admin-requests.json)、[1024 请求记录](1024x900-admin-requests.json)。 |
| A5 真实权限边界 | 通过 | B 以业务身份先取得令牌；A 经 UI 将其提升为 `ADMIN` 后，B 原令牌 `GET /api/admin/users` 为 200；A 降回业务角色后同一令牌为 403 `FORBIDDEN`，无管理数据。见 [1440 管理员接口校验](1440x900-admin-api-checks.json)、[1024 管理员接口校验](1024x900-admin-api-checks.json)。 |
| A6 内置与当前账号 | 通过 | 内置启用管理员行没有停用按钮并显示「内置账号 · 不可停用」；当前账号停用按钮禁用并提示；用合法参数直接 PATCH 两者均为 409 `CONFLICT`，状态不变且无成功变更审计。见 [1440 内置保护](1440x900-admin-builtin-protected.jpg)、[1024 内置保护](1024x900-admin-builtin-protected.jpg)、[1440 API 校验](1440x900-admin-api-checks.json)、[1024 API 校验](1024x900-admin-api-checks.json)。 |
| A7 最后一位管理员 | 通过 | 以唯一启用管理员 A 打开自身降级弹窗：显示「至少保留一个系统管理员账号」并禁用保存；直接 PATCH 为 409 `CONFLICT`。另用请求中止故障注入验证前置管理员数量查询失败时仍禁用保存并提示无法核实。见 [1440 最后管理员保护](1440x900-admin-last-admin-protected.jpg)、[1440 核实失败](1440x900-admin-last-admin-check-failed.jpg)、[1024 最后管理员保护](1024x900-admin-last-admin-protected.jpg)、[1024 核实失败](1024x900-admin-last-admin-check-failed.jpg)。 |
| A8 冲突反馈 | 通过 | 两名可控启用管理员 A/B：A 打开自身降级弹窗后，B 在另一会话合法自降级；A 提交旧弹窗得到服务端 409，界面提示「账号状态已变化或受到保护，请刷新后重试。」，不假报成功；A 仍为管理员，B 已恢复。见 [1440 冲突反馈](1440x900-admin-last-admin-conflict.jpg)、[1024 冲突反馈](1024x900-admin-last-admin-conflict.jpg)。 |
| A9 业务账号拒绝 | 通过 | 业务账号访问 `/admin/users` 被路由到 403；用其令牌调用 `GET /api/admin/users`、`GET /api/admin/audit-logs`、一次合法参数的合成目标 PATCH 均为 403 `FORBIDDEN`，目标状态不变。见 [1440 业务账号拒绝](1440x900-admin-business-denied.jpg)、[1024 业务账号拒绝](1024x900-admin-business-denied.jpg)、[1440 API 校验](1440x900-admin-api-checks.json)、[1024 API 校验](1024x900-admin-api-checks.json)。 |
| A10 审计 | 通过 | 真实审计记录超过 20 条；默认第 1/2 页来回、20/50 每页切换、今日时间边界与未来空结果、操作人精确账号解析为 `actorId`、不存在操作人提示、操作类型与关键词组合、空结果、重置默认筛选和分页。请求参数由 [1440 请求记录](1440x900-admin-requests.json)、[1024 请求记录](1024x900-admin-requests.json) 核对。见 [1440 审计第二页](1440x900-admin-audit-page-two.jpg)、[1024 审计第二页](1024x900-admin-audit-page-two.jpg)、[1440 审计详情](1440x900-admin-audit-detail.jpg)、[1024 审计详情](1024x900-admin-audit-detail.jpg)。 |
| A11 审计闭环 | 通过 | 每个尺寸先记录审计最大 ID，随后 A 只对 LIVE012 做停用、启用、两次角色变更；数据库按新增 ID/操作者/目标核对恰好四条成功记录 `ACCOUNT_DISABLED`、`ACCOUNT_ENABLED`、`ACCOUNT_ROLE_CHANGED`×2，均有请求 ID；再在审计页按操作人和关键词筛选，逐条打开详情核对目标、操作者与请求 ID。见 [1440 四条审计](1440x900-admin-audit-four.jpg)、[1024 四条审计](1024x900-admin-audit-four.jpg)、[1440 审计详情](1440x900-admin-audit-detail.jpg)、[1024 审计详情](1024x900-admin-audit-detail.jpg)。 |
| A12 脱敏 | 通过（本批范围） | 插入独特合成消息标记后，分页读取全部 `GET /api/admin/audit-logs` 响应、审计列表与详情页面文本：未发现该消息正文标记、BCrypt 哈希、`Bearer`/`Authorization` 或 GitHub/模型密钥样式字符串；API 返回的 `detail` 只含约定安全字段。完整提示词原文与 Skill/模型配置审计留待第 9 节 B2/B3 的专用场景。见 [1440 审计详情](1440x900-admin-audit-detail.jpg)、[1024 审计详情](1024x900-admin-audit-detail.jpg)、[1440 最终审计页](1440x900-admin-audit-final.jpg)、[1024 最终审计页](1024x900-admin-audit-final.jpg)。 |

两个尺寸均为 **PASS**；每个尺寸的 `admin-api-checks.json` 记录 15 项受控接口状态/业务码，`responses-admin.json` 记录管理员页面的方法、路径与 HTTP 状态码。

### M0–M3 本轮回归

| 阶段 | 两个尺寸结果 | 证据 |
| --- | --- | --- |
| M0 / #7 | 通过。真实登录后刷新恢复会话；停用后旧会话清理、显示停用提示，停用重登返回 401 `AUTH_ACCOUNT_DISABLED`。 | [1440 刷新恢复](1440x900-chat-refresh-recovered.jpg)、[1024 刷新恢复](1024x900-chat-refresh-recovered.jpg)、[1440 停用旧会话](1440x900-chat-disabled-session.jpg)、[1024 停用旧会话](1024x900-chat-disabled-session.jpg)。 |
| M1 / #8 | 通过。首条真实消息 POST 成功后丢弃浏览器响应，点击重试复用同一非空幂等键，页面和数据库各 1 条；真实聊天 SSE 403 后 4.2 秒观察窗口内无新增聊天流请求。 | [1440 响应丢失](1440x900-chat-response-lost.jpg)、[1440 重试](1440x900-chat-network-retry.jpg)、[1440 SSE 403](1440x900-chat-sse-forbidden.jpg)、[1024 响应丢失](1024x900-chat-response-lost.jpg)、[1024 重试](1024x900-chat-network-retry.jpg)、[1024 SSE 403](1024x900-chat-sse-forbidden.jpg)。 |
| M2 | 通过。修复详情就绪等待后，从会话相关事项进入事件并等待真实标题与 `aria-busy=false`，定位来源消息；引用证据提交绑定答复，问题 7/8 各新增 1 条答复并变为 `REPLIED`；个人待办保存、刷新、滚入视口与数据库一致。 | [1440 来源](1440x900-workbench-source-message.jpg)、[1440 绑定答复](1440x900-workbench-bound-reply.jpg)、[1440 刷新待办](1440x900-workbench-todo-after-refresh.jpg)、[1024 来源](1024x900-workbench-source-message.jpg)、[1024 绑定答复](1024x900-workbench-bound-reply.jpg)、[1024 刷新待办](1024x900-workbench-todo-after-refresh.jpg)。 |
| M3 | 通过。仅模型用 Stub LLM；1440 运行 1–4、1024 运行 5–8。确认前任务数不变，确认与重放均 200，任务数 1440 `2→3→3`、1024 `3→4→4`；拒绝、待审批时取消、运行中停止均不新增任务或问题，停止后等待超过 4 秒状态仍为 `CANCELLED`。 | [1440 待审批](1440x900-agent-pending.jpg)、[1440 确认](1440x900-agent-confirm.jpg)、[1440 拒绝](1440x900-agent-reject.jpg)、[1440 停止](1440x900-agent-stop.jpg)、[1024 待审批](1024x900-agent-pending.jpg)、[1024 确认](1024x900-agent-confirm.jpg)、[1024 拒绝](1024x900-agent-reject.jpg)、[1024 停止](1024x900-agent-stop.jpg)。 |

未执行：外部模型推理、浏览器创建问题单（`create_question`）、Nginx/Redis 本地业务链路、P1。PASS 仅代表本轮前端验证范围，不等于验收负责人已签字。

## 命令与实际结果

| 命令 | 结果 |
| --- | --- |
| `npm ci` | 通过，安装 345 个包（Node v24.22.1，CI 依赖弃用提示不阻断） |
| `node scripts/tokens.mjs --check` | 退出 0 |
| `npm run verify` | 退出 0（契约、ESLint、237 项单测、vue-tsc、Vite 构建） |
| `npm run test:e2e -- --workers=3` | **36/36 通过**，Chrome 双尺寸，业务用例使用测试替身 |
| `node --check scripts/live/*.mjs` | 全部退出 0 |
| `node node_modules/eslint/bin/eslint.js scripts/live --max-warnings 0` | 退出 0 |
| `node scripts/live/run.mjs 1440` | 退出 0；chat、workbench、agent PASS |
| `node scripts/live/run.mjs 1440 admin` | 退出 0；A1–A12 PASS |
| `node scripts/live/run.mjs 1024` | 退出 0；chat、workbench、agent PASS |
| `node scripts/live/run.mjs 1024 admin` | 退出 0；A1–A12 PASS |

`npm run verify` 的单测为 36 个测试文件、237 项全部通过；常规 E2E 36 项全部通过。CI 的 backend/frontend/compose 结果见 PR #10 对应 HEAD 的检查（本报告不代替 CI）。

## 执行说明与首跑修正

- 1440 业务首跑在 `/login` 的 `page.goto` 超过 10 秒：Vite 首次模块转换约 10 秒，属冷启动时序，非业务失败；预热同一真实模块后重跑三项全通过，未修改业务断言。
- 1024 管理首跑在审计组合筛选断言失败：同一隔离库跨两个尺寸复用后，`actor=LIVE013 + actionType=ACCOUNT_ROLE_CHANGED + q=LIVE012` 的累计行数从 4 变为 8。脚本已改为按数据库当前期望量断言；本尺寸 A11 仍独立核对新增 4 条。
- 同一阶段 Vite 因监听补丁工具临时目录产生 EBUSY 异常退出一次；重启 Vite 后复跑通过。属本地运行环境问题，不是前端产品缺陷。
- 两个尺寸的基账号 LIVE011(OPS)/LIVE012(FRONTLINE)/LIVE013(ADMIN) 在每次 admin 结束后恢复；LIVEBUILT、LIVEADM2、LIVEPG01–25 等合成夹具删除，避免影响第二个尺寸。

## 复现

1. 在公共基线 `8cc0146` 上启动 Spring `prod`，连接本机一次性空库 `astra_live`（端口 13316），禁用 Redis 健康检查，使用独立 JWT 与模型加密密钥；模型配置指向本机 `scripts/live/llm.mjs`（18481）。Vite 在 14173。
2. 在 `frontend/` 运行 `npm ci`；设置仅用于本轮的 `ASTRA_LIVE_ISOLATED=1`、合成账号密码 `ASTRA_LIVE_PASSWORD`、隔离库 root 的 `MYSQL_PWD` 与 `ASTRA_EVIDENCE_DIR`，运行 `node scripts/live/run.mjs 1440`、`node scripts/live/run.mjs 1024`。管理链路分别运行 `node scripts/live/run.mjs 1440 admin`、`node scripts/live/run.mjs 1024 admin`。
3. 脚本只在本轮隔离库工作：仅在空用户表时初始化三账号；管理链路用 SQL 准备专用合成夹具并在 finally 清理；所有权限、状态、角色与审计变更均通过真实 UI 或浏览器已认证 API 执行。
