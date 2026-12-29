# astra-core

群聊与基础服务模块（`backend/astra-core`）。当前交付 [ITER 1][core]（#15）生产服务：
六个 `core.api` 接口的可注入实现、消息发送幂等（BR-13）、登录/通讯录/会话/消息/上下文/SSE 的 HTTP 接口。

## 生产 Bean（供 Agent / Workbench / App 注入）

| 接口 | 实现 | 说明 |
|---|---|---|
| `CurrentUserProvider` | `identity.service.CurrentUserServiceImpl` | `requireActive(userId)` 每次从 `iam_user` 读取当前状态与角色（停用抛 `AUTH_ACCOUNT_DISABLED`，#7 契约）；`requireCurrent()` 从 SecurityContext 取请求身份后重读库。异步任务（如 Agent Run 所有人）直接传 userId，不依赖请求线程。 |
| `AuditService` | `audit.service.AuditServiceImpl` | 只追加 `audit_log`；加入调用者事务（发送与审计同事务回滚）。 |
| `UserDirectoryQuery` | `identity.service.DirectoryService` | 批量用户资料（管理员不进业务目录）；`requireActiveBusinessUser` 校验活跃业务用户。 |
| `ConversationQuery` | `chat.service.ConversationQueryImpl` | 成员资格校验：非成员/不存在 404，管理员 403（#8 契约），停用 401 专用码。 |
| `MessageQuery` | `chat.service.MessageQueryImpl` | `findVisible` 按成员裁剪；`visibleMessages` 取最近 limit 条升序返回（[from,to) 窗口）。 |
| `MessageCommand` | `chat.service.MessageCommandImpl` | BR-13 幂等发送（见下）；事务提交后才推送 SSE。 |
| 其他 | `JwtTokenService`（HS256 签发/校验）、`AuthService`（登录）、`ChatQueryService`（列表/详情/游标分页/上下文/单聊）、`ChatStreamService`（SSE）、`ChatEventBus`（进程内事件） | |

## HTTP 接口

`POST /api/auth/login`（BCrypt；密码正确且停用 → 401 `AUTH_ACCOUNT_DISABLED`；账号不存在/密码错误 → 401 `UNAUTHORIZED` 统一文案）、`GET /api/auth/me`、`POST /api/auth/logout`；
`/api/directory/*`（部门/人员搜索/资料卡含共同群聊/群聊列表）；
`GET /api/conversations`（filter=all/group/dm/at + q 搜索 + 分页）、`POST /api/conversations/direct`（获取或创建单聊，`direct_key` 唯一）、`GET /api/conversations/{id}`、`GET|POST /api/conversations/{id}/messages`（游标分页；发送支持 `X-Idempotency-Key`）、`GET /api/messages/{id}`（前后上下文）、`GET /api/chat/stream`（SSE）。

## BR-13 幂等（技术方案 §3.4）

- 会话行 `FOR UPDATE` 串行发送 → 校验（成员/活跃/引用同会话/@ 活跃成员/长度）。
- 客户端键：`(sender, conversation, client_key_hash)` 查重，保留 24h；完整指纹相符返回原消息 `deduplicated=true`，不符 409。
- 内容窗口：60 秒桶内同正文+同引用去重（`created_at` 实际时间差校验）；intent 指纹为 `[conversationId, replyTo|0, content, 升序去重 mentions, intent]` JSON 的 SHA-256。
- 新消息/提及/去重记录/会话 `last_message_at`/`MESSAGE_SENT` 审计同一事务；`TransactionSynchronization.afterCommit` 后才发布 `message.created`/`conversation.updated`。
- 普通 chat 发送 intent 固定 `chat`、不接收 questionId（#15/FR-MSG-10）；workbench 答复用 `wb:<qid>:<evidence>` intent 在其自身事务内调用。

## 运行与验证

```powershell
cd backend
mvn -B -pl astra-core -am test                                  # 非容器：M0 夹具测试
mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify    # 含真实 MySQL8/Redis7 容器测试
```

测试布局（`src/test`）：

- `CoreApiM0Test` + `support/CoreApiTestDouble`：M0 内存替身（保留；与 #7 契约对齐，停用返回专用错误码）。
- `support/CoreMysqlTestBase`：MySQL8 + Redis7 容器、Flyway 正式迁移建表、样例口径夹具（U008/会话 4/消息 803/U020 非成员/U019 停用/SA01 管理员）。
- `CoreServicesMysqlTest`：六个接口的服务级验证（停用信号、审计落库、成员裁剪、管理员隔离、同键重放/409/窗口去重、非法引用与 @）。
- `AuthChatHttpMysqlTest`：MockMvc + 测试 JWT 过滤器（`support/CoreTestSecurityConfiguration`，镜像 app 安全链与 #14 提案）：登录成功/凭据错误/停用/过期 token、错误信封 requestId、管理员 403（含 SSE 不建流）、非成员 404、HTTP 重放与 409、SSE 建流与提交后 `message.created` 推送。

## 真实应用启动验证（2026-12-29）

Docker MySQL8（含 `02_seed_sample.sql`，21 账号/10000 消息）+ Redis7 下运行 `astra-app`：

- `/actuator/health` → `{"status":"UP"}`（Flyway V1/V2 自动迁移）。
- `POST /api/auth/login`（U008/Astra@2026）→ 200：JWT、过期时间、完整资料（含共同群聊 C001/C003/C004 与成员数、主管王磊）。
- 错误密码 → 401 `UNAUTHORIZED`「账号或密码错误」；U019（停用，凭据正确）→ 401 `AUTH_ACCOUNT_DISABLED`「账号已停用…」；信封含 `requestId`。

## 已知边界与待协调

- **#14（JWT 过滤器接线）**：app 的 `SecurityConfig` 尚未注册 JWT 过滤器；登录/健康检查可用，其余 `/api/**` 需 #14 在 astra-app 接入 `JwtTokenService` + `CurrentUserProvider`（测试内已有等价实现可参考 `CoreTestSecurityConfiguration`）。
- **#7/#8 契约**：`AUTH_ACCOUNT_DISABLED` 错误码与 403 声明来自 PR #20（`chore/acceptance-auth-chat-contract`），已并入本分支，待其先合入 main。
- 登录限流（Redis）、审计管理查询、管理员账号管理属后续迭代；SSE 多实例扩展（Redis Pub/Sub）为 P1 预留。
- M0 内存替身仅用于测试，不得注册到生产上下文。
