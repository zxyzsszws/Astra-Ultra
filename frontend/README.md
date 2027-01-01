# Astra Frontend（Vue 3 + TypeScript + Vite）

正式项目使用 [OpenAPI](../docs/openapi.yaml) 和 [界面设计](../docs/ui-design.md)。下表列出前端入口和可复验的操作。业务链路是否通过真实环境验收，以 [#16](https://github.com/zxyzsszws/Astra-Ultra/issues/16) 和验收记录为准。

| 阶段 | 入口 | 复验重点 |
| --- | --- | --- |
| M0 | `/login` | 登录、刷新恢复身份、直达受保护地址、角色导航、拒绝越权、退出 |
| M1 | `/messages`、`/directory` | 搜索与筛选会话、历史翻页、引用定位、提及、发送重试、实时消息、成员资料和发起单聊 |
| M2 | `/work`、`/work/event/:itemId`、`/work/question/:itemId` | 相关事项、来源消息、任务和个人待办、按问题回复及证据引用 |
| M3 | 业务侧 AI 助手、`/admin/skills`、`/admin/model` | 携带上下文、流式回答与过程回放、写入审批、Skill 提示词与工具白名单、模型连接测试和保存 |
| M4 | `/admin/users`、`/admin/audit` | 筛选账号、停启用和角色变更、管理员保护、只读审计、脱敏详情及分页 |

工作回顾和数据看板属于 P1，当前仅为业务管理人员保留入口。

## 本地联调

1. 推荐 Node 24.15+。在 `frontend/` 执行 `npm ci`、`npm run verify`，再以 `npm run dev` 启动。Vite 将 `/api` 代理到 `localhost:8080`。
2. 使用已获授权的测试账号。业务账号默认进入 `/work`，管理员默认进入 `/admin/users`。直达 `/messages?cid=4` 时将示例数字换成当前账号有权查看的会话 ID。路由守卫控制页面展示，服务端负责最终授权。
3. 当前标签页用 `sessionStorage` 保存 JWT，刷新时通过 `/api/auth/me` 恢复身份。消息和工作台回复草稿仅在本次登录的页面内存中保留。切换页面后重试相同请求会复用对应草稿的 `X-Idempotency-Key`。整页刷新、退出或关闭标签页后草稿丢失。
4. 从进展、任务或普通证据打开会话时，弹窗默认进入阅读模式。点击「去回复」会引用定位到的消息。普通消息通过 `POST /api/conversations/{conversationId}/messages` 发送，群聊可提及成员。消息中的「@我」根据服务端返回的成员 ID 显示。
5. 工作台回复框及从问题来源打开的绑定答复调用 `POST /api/workbench/replies`。绑定答复带 `questionId`，引用原消息时带 `replyToMessageId`。当前契约未为此接口定义 `mentionedUserIds`，绑定答复不提供群聊点名。验收时检查幂等重试、问题状态刷新和审计。没有服务端时应用不会自动切换到测试替身。

## 目录约定

```
src/
├─ api/        按模块封装 REST 调用（auth/chat/directory/workbench/agent/admin）
├─ sse/        fetch-event-source 封装（Agent Run SSE / Chat SSE）
├─ stores/     Pinia stores
├─ router/     Vue Router 与角色导航守卫（仅展示层）
├─ components/ 设计系统与业务通用组件
├─ composables/ 消息历史、草稿投递、Agent 会话等交互逻辑
├─ styles/     设计 token CSS Variables 与基础样式
├─ utils/      时间/Markdown 安全渲染/contextRef 等工具
└─ views/      路由页面
```

## 说明

- 依赖清单依据 `docs/technical-design.md` §1：Vue 3、Vue Router、Pinia、Element Plus（按需引入）、Axios、@microsoft/fetch-event-source、markdown-it、DOMPurify、dayjs；测试使用 Vitest。
- `src/styles/tokens.css` 映射 [设计令牌](../docs/design-tokens.json)和 Element Plus 主题，通用控件样式位于 `src/styles/base.css`。令牌获批变更后，运行 `node scripts/tokens.mjs` 更新 CSS。用 `node scripts/tokens.mjs --check` 只读检查文件是否同步。
- `npm run verify` 串行检查 OpenAPI、生成类型、ESLint、Vitest 和包含 vue-tsc 的构建。契约调整后运行 `npm run api:generate` 并提交生成文件。用 `import type { operations, components } from './generated'` 在 src/api 内引用。

## 浏览器验收

构建后执行 `npx playwright install chromium` 和 `npm run test:e2e`。已安装 Chrome 时可设置 `ASTRA_BROWSER_CHANNEL=chrome` 使用本机浏览器。默认由 Playwright 在 4173 端口启动 Vite preview。

- 本地回归时清空 `ASTRA_E2E_URL`。业务用例在浏览器中拦截 API，使用合成数据覆盖 1440×900 和 1024×900。将 `ASTRA_EVIDENCE_DIR` 指向本次提交专属的本地目录，可保存按页面和尺寸命名的截图。禁止在截图、测试代码或日志中使用真实密钥和私人业务数据。
- 部署检查时将 `ASTRA_E2E_URL` 指向已授权的验收环境，参考[完整命令](../README.md)。入口与代理测试走部署服务。拦截了业务 API 的用例仍属于替身验证。真实联调需另外复验登录、发送和重连、工作台写入、Agent 审批与管理操作，并核对后端持久化和审计结果。
- 跨组接口归属与联调顺序见[并行开发指南](../docs/parallel-development.md)。
