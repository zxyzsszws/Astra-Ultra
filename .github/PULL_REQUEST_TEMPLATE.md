<!-- 共享账号的所有 PR 评论和回复须以本人模块或角色标识开头，如 [frontend]、[core]、[workbench]、[agent]、[acceptance]、[owner]。完整约定见 docs/github-mcp-workflow.md。 -->

## 关联
- FR/BR/UC：
- Issue/变更请求：

## 变更内容
- 负责模块：
- 来源分支（模块开发必须由 `dev/<module>` 发起；短期 `feat/fix/<module>-*` 须先合回 `dev/<module>`；验收自身改动为 `chore/acceptance-*`）：
- 改动摘要：
- 影响文件/模块：

## 文档与契约
- [ ] 已同步 `docs/openapi.yaml` / `docs/api-design.md`（如涉及接口）
- [ ] 已同步 `docs/database-design.md` / Flyway 迁移（如涉及库表）
- [ ] 已同步 `docs/ui-design.md` / `docs/design-tokens.json`（如涉及 UI）
- [ ] 其他文档更新：

## 验证证据
- [ ] 后端 `mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify`（附 DatabaseSmokeTest 执行结果）
- [ ] 前端 `lint` / `typecheck` / `test:unit` / `build`
- [ ] Compose 四服务健康、Playwright 部署冒烟、契约与迁移验证
- 实际命令与结果：
- 截图/录屏（前端）：

## 风险与回滚

## 自检
- [ ] 无未授权的 `prototype/` 变更（单独替换须说明用户授权、来源与校验）；未引入未批准依赖；未提交密钥/构建产物
- [ ] 只修改自己负责模块（或已获跨模块批准）
- [ ] 功能符合当前已批准需求/变更请求
