# Astra Frontend（Vue 3 + TypeScript + Vite 骨架）

当前仅搭建工程骨架，页面与业务代码按 `docs/ui-design.md`、`docs/openapi.yaml`、`docs/technical-design.md` 在 M1~M4 实现。

## 目录约定

```
src/
├─ api/        按模块封装 REST 调用（auth/chat/directory/workbench/agent/admin）
├─ sse/        fetch-event-source 封装（Agent Run SSE / Chat SSE）
├─ stores/     Pinia stores
├─ router/     Vue Router 与角色导航守卫（仅展示层）
├─ components/ 设计系统与业务通用组件
├─ features/   按功能域组织页面与交互（auth/shell/workbench/messages/directory/agent/admin）
├─ styles/     设计 token CSS Variables 与基础样式
├─ utils/      时间/Markdown 安全渲染/contextRef 等工具
└─ views/      路由页面
```

## 说明

- 依赖清单依据 `docs/technical-design.md` §1：Vue 3、Vue Router、Pinia、Element Plus（按需引入）、Axios、@microsoft/fetch-event-source、markdown-it、DOMPurify、dayjs；测试使用 Vitest。
- `src/styles/tokens.css` 仅为占位，实现时以 `docs/design-tokens.json` 为准。
- 推荐 Node 24.15+。在 frontend 运行 `npm ci`，开发使用 `npm run dev`，Vite 将 /api 代理到 localhost:8080。
- `npm run verify` 串行检查 OpenAPI、生成类型、ESLint、Vitest 和包含 vue-tsc 的构建。契约调整后运行 `npm run api:generate` 并提交生成文件。用 `import type { operations, components } from './generated'` 在 src/api 内引用。
- 构建后执行 `npx playwright install chromium` 和 `npm run test:e2e`，默认启动 Vite preview。设置 `ASTRA_E2E_URL` 时直接测试部署入口及反向代理，见[完整命令](../README.md)。跨组约定见 [并行开发指南](../docs/parallel-development.md)。
