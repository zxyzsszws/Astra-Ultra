# PR #10 · 基线重新同步记录（c586da1）

2026-12-30 晚间。本轮交付推送后，`main` 新增验收侧提交 [#27](https://github.com/zxyzsszws/Astra-Ultra/pull/27) `c586da1`（宿主机打包后端镜像并自动导入 Compose 样例数据）。按 HANDOFF-M4 §7 重新合入并复核受影响范围。

- 合并提交：`65ba5c4`（父 `2b05a93` 与 `c586da1`），无冲突；`dev/frontend` 现包含 `main@c586da1`。
- `c586da1` 仅修改验收/部署与文档 9 个文件：`.env.example`、`.github/workflows/verify.yml`、`README.md`、`backend/.dockerignore`、`backend/Dockerfile`、`compose.yaml`、`database/README.md`、`docs/acceptance-gates.md`、`docs/technical-design.md`。未修改 `frontend/`、`docs/openapi.yaml`、前端生成类型或依赖锁文件。
- 合并提交时相对新 main 的 PR 差异为 217 个前端文件；加入本同步记录后，最终 PR 差异为 218 个文件（217 个原交付文件 + 本记录），全部位于 `frontend/`；无模块外前端贡献。
- 在新合并提交上复跑：`node scripts/tokens.mjs --check` 退出 0；`npm run verify` 退出 0（36 个测试文件、238/238 单测、契约、ESLint、vue-tsc、Vite 构建）；`npm run test:e2e -- --workers=3` 36/36 通过（Chrome 双尺寸，业务为替身）。前端产品/联调代码 SHA 未变，M0–M4 真实联调证据仍适用 `cf63fb2` 的实测（见 [main-8cc0146](../main-8cc0146/README.md) 与 [m4extra-cf63fb2](../m4extra-cf63fb2/README.md)）。
- 本轮未在本地重跑 Compose（无 Docker）；`c586da1` 触及的 CI/Compose 由最终 HEAD 的 PR/分支 CI 重新核验，结果见 PR #10 最新检查与回写评论。
