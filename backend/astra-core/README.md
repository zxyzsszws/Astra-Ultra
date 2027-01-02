# astra-core

群聊与基础服务模块（`backend/astra-core`）。当前交付 [ITER 1][core]（#15）生产服务、M4 系统管理接口与
Iter 3 C1/C2（#54/#53）：消息稳定快照分页、消息候选搜索、会话按名称/编号查找、`canSend` 与原文定位权限复核。

## 生产 Bean（供 Agent / Workbench / App 注入）

| 接口/服务 | 实现 | 说明 |
|---|---|---|
| `CurrentUserProvider` | `identity.service.CurrentUserServiceImpl` | `requireActive(userId)` 每次从 `iam_user` 读取当前状态与角色（停用抛 `AUTH_ACCOUNT_DISABLED`，#7 契约）；`requireCurrent()` 从 SecurityContext 取请求身份后重读库。异步任务（如 Agent Run 所有人）直接传 userId，不依赖请求线程。 |
| `AuditService` | `audit.service.AuditServiceImpl` | 只追加 `audit_log`；加入调用者事务（发送与审计同事务回滚）。 |
| `UserDirectoryQuery` | `identity.service.DirectoryService` | 批量用户资料（管理员不进业务目录）；`requireActiveBusinessUser` 校验活跃业务用户。 |
| `ConversationQuery` | `chat.service.ConversationQueryImpl` | 成员资格校验：非成员/不存在 404，管理员 403（#8 契约），停用 401 专用码。 |
| `MessageQuery` | `chat.service.MessageQueryImpl` | `findVisible` 按成员裁剪；`visibleMessages` 取最近 limit 条升序返回（[from,to) 窗口）；`visiblePage` 提供稳定快照分页（Iter 3 C1，见下）。 |
| `MessageCommand` | `chat.service.MessageCommandImpl` | BR-13 幂等发送（见下）；事务提交后才推送 SSE。 |
| 系统管理 | `admin.service.AdminUserService`、`admin.service.AuditQueryService`、`admin.service.AdminGuard` | 管理员身份服务层复核（每次读库，非 ADMIN 403）；用户查询/统计、启停、角色修改与保护规则；审计只读筛选分页。 |
| 其他 | `JwtTokenService`（HS256 签发/校验）、`AuthService`（登录）、`ChatQueryService`（会话列表/详情/游标分页/上下文候选/单聊）、`MessagePageCursorCodec`（快照游标签名）、`ChatStreamService`（SSE）、`ChatEventBus`（进程内事件） | |

## HTTP 接口

`POST /api/auth/login`（BCrypt；密码正确且停用 → 401 `AUTH_ACCOUNT_DISABLED`；账号不存在/密码错误 → 401 `UNAUTHORIZED` 统一文案）、`GET /api/auth/me`、`POST /api/auth/logout`；
`/api/directory/*`（部门/人员搜索/资料卡含共同群聊/群聊列表）；
`GET /api/conversations`（filter=all/group/dm/at + q 搜索名称/编号/最近摘要 + 分页）、`POST /api/conversations/direct`（获取或创建单聊，`direct_key` 唯一）、`GET /api/conversations/{id}`（含 `canSend`）、`GET|POST /api/conversations/{id}/messages`（游标分页；发送支持 `X-Idempotency-Key`）、`GET /api/messages/candidates`（消息候选：q/会话筛选/分页）、`GET /api/messages/{id}`（前后上下文，定位前复核权限）、`GET /api/chat/stream`（SSE）。

Iter 3 C1/C2 增量（`#54`/`#53`）：

- `MessageQuery.visiblePage(actor, conversationId, fromInclusive, toExclusive, cursor, limit)` 返回 `Page(items, nextCursor, hasMore)`。`items` 按 `(sentAt DESC, id DESC)`；首页短事务（`REQUIRES_NEW`）按发送同序锁会话行并取已提交最大 ID 作为快照上界，释放锁后按 `(sent_at,id)` 键集读取；`limit` 1～100。游标 HMAC 签名绑定 actor/会话/窗口/上界/排序版本/锚点；每页重新校验活跃业务用户与成员。详见 `MessageQuery` Javadoc 与 `#54`。
- 会话列表/详情/消息上下文返回服务端计算的 `canSend`（实时调用 `ConversationQuery.requireWritable`；不可写为 false，鉴权错误向上抛出）。
- `GET /api/messages/candidates`：仅返回当前用户为成员的会话中的消息；`q` 匹配消息编号或正文，`conversationId` 限定会话；无关键词按 `(sent_at DESC, id DESC)`；先成员过滤，再计数、分页、摘要；返回 MESSAGE 候选（发言人、会话名、时间、摘录）。
- `GET /api/messages/{messageId}` 读取前后上下文后在返回前再次复核成员/角色；撤权或删除成员后 404，不返回正文。

管理员接口（生产安全链限制 `/api/admin/**` 为 `ADMIN`）：

- `GET /api/admin/users`（#75 / OpenAPI 0.4.1）将 `q`、`departmentId`、`role`、`status` 取交集，再按账号 ID 升序分页。`departmentId` 可省略，传入时须为正整数（int64），非法值返回 400。`total` 为命中总数，`stats` 和 `departmentOptions` 始终覆盖全部账号，含停用账号。部门按 ID 去重升序，仅含 `id` 和 `name`，无账号的部门不列出。合法空结果仍返回两项全量数据。
- `PATCH /api/admin/users/{userId}/status`：启用/停用；内置管理员不可停用、当前登录账号不可停用；任何导致启用管理员为 0 的变更返回 409。
- `PATCH /api/admin/users/{userId}/role`：修改角色；不能移除最后一个启用中的管理员（409）；当前管理员修改自身角色且仍有其他管理员时允许，旧令牌下一次请求按数据库新角色判断。
- `GET /api/admin/audit-logs`：from/to、actorId、actionType、q、分页；只读；不查询消息表，`detail` 仅返回安全字段白名单。

## BR-13 幂等（技术方案 §3.4）

- 会话行 `FOR UPDATE` 串行发送 → 校验（成员/活跃/引用同会话/@ 活跃成员/长度）。
- 客户端键：`(sender, conversation, client_key_hash)` 查重，保留 24h；完整指纹相符返回原消息 `deduplicated=true`，不符 409。
- 内容窗口：60 秒桶内同正文+同引用去重（`created_at` 实际时间差校验）；intent 指纹为 `[conversationId, replyTo|0, content, 升序去重 mentions, intent]` JSON 的 SHA-256。
- 新消息/提及/去重记录/会话 `last_message_at`/`MESSAGE_SENT` 审计同一事务；`TransactionSynchronization.afterCommit` 后才发布 `message.created`/`conversation.updated`。
- 普通 chat 发送 intent 固定 `chat`、不接收 questionId（#15/FR-MSG-10）；workbench 答复用 `wb:<qid>:<evidence>` intent 在其自身事务内调用。

## Iter 3 并发幂等修复（#66 / 技术方案 §3.4）

- 首轮（PR #67）：MySQL 默认 `REPEATABLE-READ` 下，请求在等待会话锁前已建立一致性读快照，锁后普通 `SELECT` 看不到先提交者的去重记录，继续插入触发 `chat_message_dedupe` 唯一键 1062/500。曾以锁后 `FOR UPDATE` 当前读修复同会话可见性；但跨会话并发时，去重表未命中键的锁定读会在共享 `uk_chat_dedupe_client` 上取得 supremum/稀疏 gap lock（`findInWindow` 实际走 `uk_chat_dedupe_client` + filesort），不同会话行锁无法隔离，形成间隙锁与插入意向锁 1213。
- 现修复：独立发送把会话行锁作为第一笔数据库操作（锁定读不建立一致性读快照），锁后的活跃用户/成员校验及普通查询建立锁后快照；去重、引用目标、回放原消息/提及全部改为普通读，不再在共享去重索引上加锁。外层事务（如 Workbench）锁会话后通过短 `REQUIRES_NEW` 只读事务 `MessageSendVisibilityReader` 读取最新已提交视图；先评估外层事务当前视图以保留本事务未提交消息的回放，再评估新视图；写仍加入调用方事务，不拆消息事务。未改隔离级别/配置/迁移/契约，无全局串行化、无重试、不吞唯一冲突或异常。
- 另一竞态根因：临时消息 code 原为 `"MA-" + System.nanoTime()`，并发线程可能取到相同值，在 `uk_chat_message_code` 形成唯一键 gap 死锁；现改为 UUID 截断的高熵占位，插入后仍更新为正式 `MA{id}`。
- 结果：默认隔离级别下，4 个并发 HTTP 发送同参（有键/无键）均 4×200、同一 `message.id`、仅一份 `deduplicated=false`；同键不同正文/提及/引用 1×200+3×409；跨会话独立发送（同/不同发送人，10 轮×3，有键/无键）30/30 均 200、非重放、ID 各异、消息/去重/审计/提交后通知各一次；外层旧快照并发 30/30 成功；外层事务内连续 send（有键/无键）可回放本事务未提交记录。
- 外层事务兼容：先建立一致性读快照的外层事务在锁后仍能读到并回放先提交消息、校验新提交的引用目标、识别同键改参冲突；外层回滚时消息/提及/去重/审计零残留且不发布通知。
- 时间边界：客户端键 24 小时内同键改参 409、超过 24 小时后清理旧键并允许新消息；无键内容窗口超过 60 秒后重新发送新消息。

## Iter 3 稳定消息分页（#54 / 技术方案 §4.5）

- 公开端口：`MessageQuery.visiblePage(...)` → `MessageQuery.Page(items, nextCursor, hasMore)`；`MessageQuery` 上为带 `UnsupportedOperationException` 的默认方法（不提供绕过权限的降级实现，旧实现/测试替身可编译）；生产实现 `MessageQueryImpl` 覆写。保留 `visibleMessages` 与原聊天游标分页。
- 首读：`TransactionTemplate(REQUIRES_NEW)` 内 `chat_conversation ... FOR UPDATE`（与发送同一行锁顺序）→ `SELECT MAX(id) FROM chat_message WHERE conversation_id=?` 当前读取得快照上界 → 提交释放；任何页面读取/装配/模型调用都不在锁内。
- 后续：`id <= 上界` 且 `(sent_at, id) < (anchorSentAt, anchorId)`，`ORDER BY sent_at DESC, id DESC LIMIT limit+1`；`hasMore = fetched.size() > limit`，末页 `nextCursor=null`。同时间按 id 继续，日/月窗按 Asia/Shanghai 转 DATETIME(3)。
- 索引：`SELECT ... FROM chat_message FORCE INDEX (idx_chat_message_conversation_time)`；MySQL 8 EXPLAIN（真实容器）为 `type=range, key=idx_chat_message_conversation_time, Extra=Using index condition; Using where; Backward index scan`。
- 游标：`MessagePageCursorCodec` 使用 `astra.jwt.secret` 经固定域分离做 HMAC-SHA256；绑定 v1、actor、会话、时间窗、上界、锚点。篡改/跨用户/跨会话/跨窗口/非法 → 400；停用 401、管理员 403、非成员/中途撤权 404；重放同游标幂等。历史消息不可编辑/删除前提下不设过期时间。
- 游标编解码器由 `MessageQueryImpl` 在首次使用 `visiblePage` 时从 `Environment` 读取 `astra.jwt.secret` 惰性创建（不新增必须装配的 Spring Bean）；使用该端口的上下文需提供该属性（生产/核心测试已配置）。
- 审计/权限：每次分页 `requireBusinessUser` + `requireReadable`；不使用连续 ID 推算数量；快照后新增（更高 id）被上界排除；与首读并发、锁释放前完成的迟提交消息由会话锁串行化后纳入；并发发送期间既分页快照保持一致。

## Iter 3 消息候选与 canSend（#53）

- `GET /api/messages/candidates` 复用 `ChatQueryService`：先取当前用户成员会话集合（或校验指定会话可读），再做计数/分页/摘要；`q` 对 `code`/`content` 模糊匹配，未提供时按时间倒序；返回 `MessageCandidate(type=MESSAGE,id,code,label,conversationId,conversationName,senderName,sentAt)`。
- `canSend` 由 `ConversationQuery.requireWritable` 实时计算结果写入 `ConversationSummary`/`ConversationDetail`；当前实现只有成员且活跃业务账号可读，因此列表/详情正常返回 true；测试用只读替身验证 false 分支。
- 会话搜索保留原 `q` 的名称/编号/最近消息摘要匹配，新增页码/页长/关键词长度校验。

## 系统管理事务与保护

### 四项组合筛选联调（#75 / #72）

先部署并验证列表服务，再在管理页启用部门筛选。切换条件回到第一页。旧响应缺少 `departmentOptions` 时禁用部门条件，已有选择需提示重置。不要从当前页推算选项或调用业务通讯录。

使用隔离样例库的管理员账号请求 `GET /api/admin/users`。下表的账号 ID 仅对应仓库样例。各页总账号数均为 21，启用 20、停用 1、管理员 1，部门 ID 均为 1～6。

| 查询字符串 | total | 当前页账号 ID |
|---|---:|---|
| `q=U00&departmentId=2&role=OPS&status=ACTIVE&pageSize=2&page=1` | 3 | 6、7 |
| 同上，`page=2` | 3 | 8 |
| 同上，`page=3` | 3 | 空 |
| `departmentId=5&status=DISABLED` | 1 | 19 |
| `departmentId=2&status=DISABLED` 或 `departmentId=999999` | 0 | 空 |

### 账号变更与审计

- 状态/角色变更与对应审计（`ACCOUNT_ENABLED`/`ACCOUNT_DISABLED`/`ACCOUNT_ROLE_CHANGED`）在同一个 `@Transactional` 内；审计写入失败时账号变更回滚。
- 加锁顺序：可能减少启用管理员数量的操作（停用账号、角色改为非 ADMIN）先按 id 升序锁定启用管理员集合，再锁目标账号；启用/提升等不减少管理员的操作只锁目标账号。并发自降级或“角色降级 + 停用”并发时一笔成功、一笔 409，不出现死锁 500。
- 保护规则：内置管理员不可停用；当前登录账号不可停用；不能移除最后一个启用中的 `ADMIN`。
- 用户/角色变更不主动吊销 JWT；生产 `JwtAuthenticationFilter` 每次请求通过 `CurrentUserProvider.requireActive` 重新读库，因此旧令牌下一次请求即按当前状态/角色处理（停用 401、角色不再满足路由 403）。
- 审计 `detail` 仅输出 `changedFields`、`status`、`reasonCode`、`toolName`、`latencyMs`、`affectedCount`；正文、令牌、密钥等其他字段不返回。审计查询为特殊只读接口，不写审计。

## 运行与验证

```powershell
cd backend
mvn -B -pl astra-core -am test                                  # 非容器：M0 夹具测试
mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify    # 含真实 MySQL8/Redis7 容器测试
```

测试布局（`src/test`）：

- `CoreApiM0Test` + `support/CoreApiTestDouble`：M0 内存替身（保留；与 #7 契约对齐，停用返回专用错误码）。
- `support/CoreMysqlTestBase`：MySQL8 + Redis7 容器、Flyway 正式迁移建表、样例口径夹具（U008/会话 4/消息 803/U020 非成员/U019 停用/SA01 管理员）。
- `CoreServicesMysqlTest`：六个接口的服务级验证（停用信号、审计落库、成员裁剪、管理员隔离、同键重放/409（含入口/提及/引用绑定）/窗口去重、非法引用与 @）。
- `AuthChatHttpMysqlTest`：MockMvc + 测试 JWT 过滤器（`support/CoreTestSecurityConfiguration`，镜像 app 安全链）：登录成功/凭据错误/停用/过期 token、错误信封 requestId、管理员 403（含 SSE 不建流）、非成员 404、HTTP 重放与 409、SSE 建流与提交后 `message.created` 推送。
- `MessageIdempotencyConcurrencyMysqlTest`：14 项真实 MySQL 默认 REPEATABLE-READ 测试——在会话锁入口设置同步屏障，覆盖 4 并发同参（有键/无键）4×200 与同一消息、同键异正文/异绑定 1×200+3×409、外层四并发同键回放、跨会话同发送人/不同发送人 10 轮×3 共 30/30 均成功、外层旧快照并发 30/30、外层旧快照回放/引用新消息/改参冲突/回滚零残留、外层同事务自回放、BR-13 24h 与 60s 时间边界；核对消息、去重、审计、提交后通知各一次。
- `AdminHttpMysqlTest`：管理员列表/统计/筛选/分页；401/403；启停与角色修改；旧令牌即时生效；内置管理员/当前账号/最后管理员保护；无效请求；审计筛选分页、只读与敏感 detail 过滤。
- `AdminAuditFailureMysqlTest`：注入失败的 `AuditService`，验证状态和角色变更在审计写入异常时回滚且不留下审计行。
- `AdminConcurrencyMysqlTest`：真实 MySQL 下在 `lockActiveAdmins` 入口设置同步屏障，覆盖两位管理员同时自降级、角色降级与停用并发；验证一笔 200、一笔 409 CONFLICT、无 500，保留 1 位启用管理员、仅新增 1 条成功审计，并核对旧令牌权限变化。
- `MessagePageCursorCodecTest`：3 项纯单测（游标往返、签名/载荷篡改、非法或不安全载荷拒绝）。
- `MessagePageMysqlTest`：8 项真实 MySQL 测试——1,500 条稀疏 ID 完整分页、页长 1/99/100、空窗、游标重放/篡改/跨用户/跨会话/跨窗口/撤权、快照后新增排除、并发发送期间分页快照稳定、迟提交并发（会话锁等待）与 EXPLAIN 索引断言。
- `MessagePageSeedC005MysqlTest`：导入真实 `database/02_seed_sample.sql`，核对 C005 1,500 条消息 15 页的 ID、顺序、完整正文、无重漏，非成员拒绝。
- `MessageCandidatesHttpMysqlTest`：消息候选按编号/正文/会话搜索、权限过滤先于计数、分页与摘录、排序、输入与 401/403/404、会话名称/编号搜索、`canSend` 真/假、原文定位含引用/@、撤权后不返回上下文。

## 真实应用 / 生产安全链验证（2026-12-30）

Docker MySQL8（`02_seed_sample.sql`，21 账号/10000 消息）+ Redis7 下，以 `prod` profile 运行最新 `astra-app`（#25 的生产 `JwtAuthenticationFilter` + `SecurityConfig` + `CurrentUserProvider`），在独立端口 18080 验证：

- 管理员和普通账号登录、错误密码 401、停用账号 401 `AUTH_ACCOUNT_DISABLED`。
- 无 token 访问管理员接口 401 `UNAUTHORIZED`（含 `requestId`），普通业务账号 403 `FORBIDDEN`，管理员 200。
- `GET /api/admin/users`：21 账号统计（active 20 / disabled 1，角色 7/8/5/1）、SA01 内置标记、管理员筛选、部门搜索（4 人）。
- 启用 U019 后其可登录；再次停用后旧令牌访问 `/api/auth/me` → 401 `AUTH_ACCOUNT_DISABLED`。
- 最后一个管理员降级 → 409；提升 U020 后内置管理员停用、当前账号自我停用 → 409；U008 角色改为 ADMIN 后旧令牌业务接口 403、恢复 OPS 后恢复；全部拒绝操作无副作用。
- 审计：`ACCOUNT_DISABLED` + U019 + actorId 筛选命中 1 条，操作人/目标/结果正确；响应不含消息正文、不含 Bearer token；分页、空结果、时间范围筛选通过。

## 已知边界与待协调

- 登录限流（Redis）、审计数据的保留/导出策略属后续迭代；SSE 多实例扩展（Redis Pub/Sub）为 P1 预留。
- 管理员接口沿用既有 OpenAPI 契约，未新增/修改公共契约文件；本次前端管理页真实联调由前端 PR #10 复验。
- Iter 3 C1/C2 未新增迁移/索引：沿用 `idx_chat_message_conversation_time`（快照查询 FORCE INDEX）与 `uk_chat_conversation_code`；候选模糊搜索在大量数据下无专用全文索引，需后续迁移由验收负责人协调。
- 当前可读会话即成员会话，`canSend` 在正常列表/详情中为 true；false 分支由只读写入策略测试替身验证，生产写权限仍由 `ConversationQuery.requireWritable`/发送校验实时决定。
- 外层事务发送在锁会话后为取得已提交视图会额外使用一个短只读连接（`REQUIRES_NEW` 只读，写入仍并入调用方事务）；验收的 4 并发 Workbench 回复在默认连接池（10）下可满足。若后续外层并发更高，需验收协调连接池配置，或由调用方在事务最开始先锁会话（公共边界调整）。
- M0 内存替身仅用于测试，不得注册到生产上下文。
