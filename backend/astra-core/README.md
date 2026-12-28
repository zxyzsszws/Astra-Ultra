# astra-core

群聊与基础服务模块（`backend/astra-core`）。当前处于 M0：交付六个公开接口的测试夹具、契约样例和交验收负责人的安全链装配提案；尚未交付真实 Service、Mapper、Controller、JWT Filter 或数据库实现。

## M0 测试夹具

- `src/test/java/com/astra/core/support/CoreApiTestDouble.java`：六个 `core.api` 接口的内存替身，覆盖活跃成员可见性、目录/负责人校验、显式客户端幂等键、60 秒内容窗口、24 小时客户端键、审计。
- `src/test/java/com/astra/core/support/CoreApiFixtures.java`：与 `database/02_seed_sample.sql` 同 ID/关系的正反例。
- `src/test/java/com/astra/core/CoreApiM0Test.java`：夹具可表达查询裁剪、发送成功、重放、409 冲突和权限拒绝。

| 项 | 值 |
|---|---|
| 正例用户 | `U008`（id 8，活跃 OPS，会话 4 成员） |
| 正例会话 | 会话 4 `C004`（传输维护协同群） |
| 正例消息 | 消息 803 `MA000803`，发送人 U011，引用 660 |
| 隐藏正例 | 会话 6、消息 819、消息 189；U008 不是会话 6 成员 |
| 非成员 | `U020`（id 20，活跃 MANAGER；不在会话 4） |
| 停用用户 | `U019`（id 19） |
| 管理员 | `SA01`（id 21） |

测试校验了：

- `U008` 可读写会话 4，只能看到消息 803，不能看到会话 6 的 819/189；
- `U020` 不能访问会话 4，但能读会话 6 的 819；
- `U019` 被拒绝，`SA01` 不能访问业务会话或业务目录；
- 消息发送成功、同键重放返回原消息、同键改正文/改 intent 返回 409；
- 无键 60 秒内相同正文与引用去重，超过窗口后新发；
- 显式客户端键超过 60 秒仍可重放，超过 24 小时后不再命中；
- 跨会话引用、非法 @、非成员发送、停用/管理员发送均被拒绝。

## 运行

```powershell
cd backend
mvn -B -pl astra-core -am test
mvn -B verify
```

需要 Docker 时追加：

```powershell
mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify
```

本地 Docker Engine 29 的最低 Docker API 为 1.40，而 Testcontainers 1.19.8 默认仍发 1.32；需要显式使用 `-Dapi.version=1.43`（或等价的受支持 API 版本）。这是测试启动参数，不改变模块依赖。

这些测试是内存替身，不是真实数据库、事务、Redis、SSE 或跨模块联调。

## M0 交验收负责人：JWT 过滤器与 app 装配需求

以下为 **提案**。`astra-app` / `astra-common` 由验收分支集中修改，本分支不直接改共享文件。

### 1. JWT 生成与校验

- 使用 HS256，密钥来自 `ASTRA_JWT_SECRET`，长度至少 256 bit；有效期取 `ASTRA_JWT_EXPIRE_MINUTES`（默认 480 分钟）。
- 必要声明：`sub=userId`、`jti`、`iat`、`exp`。角色/状态不写入也不信任 token 中的旧值。
- 过期 token 返回 401 `TOKEN_EXPIRED`；缺失、篡改或格式错误的 token 返回 401 `UNAUTHORIZED`。
- 登录接口只返回 token 与公开用户信息；密码校验使用 BCrypt（cost >= 10）；失败审计 `AUTH_LOGIN_FAILED`，错误文案不泄露账号是否存在。

### 2. `JwtAuthenticationFilter`

- 注册在 `SecurityFilterChain` 中、`UsernamePasswordAuthenticationFilter` 之前；避免同时被 Spring Boot 自动注册而执行两次。
- 只从 `Authorization: Bearer <token>` 读取 token，不读取 URL 参数；SSE `/api/chat/stream` 也复用该 header。
- 解析出 `sub` 后调用 `CurrentUserProvider.requireActive(userId)` 重新加载账号，校验 `ACTIVE` 与当前角色；停用账号持旧 token 必须被拒绝。
- 构造 principal 为 `CurrentUser`、authorities 为 `ROLE_<role>` 的认证对象放入 `SecurityContext`。
- 认证失败由过滤器/入口点输出与 `ApiError` 一致的 JSON，带 `requestId`；日志不得输出 token 或 Authorization 原文。
- 不注册默认放行 Bean、假用户或失败时回退测试身份。

### 3. `CurrentUserProvider` 实现约定

- `requireCurrent()`：从当前 `SecurityContext` 的已认证 principal 取 `CurrentUser`，无认证时 401；它不用于异步线程。
- `requireActive(long userId)`：按 userId 重新加载账号并校验 `ACTIVE`，供 JWT 过滤器、持久化 Agent Run 所有人、异步任务使用；不依赖当前请求线程。
- 每次请求按数据库当前角色/状态判断，不缓存过期的角色或停用状态。

### 4. SecurityFilterChain 现状与缺口

现有 `astra-app/.../SecurityConfig.java` 已具备：

- 无状态 Session、关闭 CSRF、关闭默认登录页；
- `/api/auth/login` 与 `/actuator/health` 放行；
- `/api/admin/**` 仅 ADMIN；
- `/api/auth/**` 认证、其余 `/api/**` 仅业务角色；
- JSON 入口点和拒绝处理器复用 `requestId`。

仍需补齐：

1. 注册 `JwtAuthenticationFilter`；
2. 把 `CurrentUserProvider` 的真实实现接入过滤器；
3. 增加 `CorsConfigurationSource` 并读取 `astra.security.cors-allowed-origins`，允许 `Authorization`、`Content-Type`、`X-Idempotency-Key`，暴露 `X-Request-Id`；
4. 生产配置下校验 JWT secret 不是开发占位值；生产不启用测试身份；
5. 登录/退出/当前用户 Controller 与 `AuthService`（M1 实现）；
6. 补安全链测试：无 token、过期 token、篡改 token、停用账号旧 token、管理员/业务路径隔离、SSE header 鉴权、401/403 JSON 带 requestId；
7. 登录限流（Redis）按 M1 任务实现，不在 M0 伪造。

### 5. 后续接入顺序

- `M1` 先实现 `CurrentUserProvider`、`UserDirectoryQuery`、`ConversationQuery`、`MessageQuery`、`MessageCommand`、`AuditService` 的真实版本。
- 工作台/Agent 只通过 `core.api` 调用，不读 `iam_*/chat_*` 表；本 M0 的内存替身不能作为生产 Bean 注入。
- 工作台和 Agent 联调时先使用样例：`U008`、会话 4、消息 803；非成员用 `U020`，停用用 `U019`，管理员用 `SA01`。
