---
name: Iteration Task
about: 验收负责人进行第 N 轮迭代需求变更后，分派给模块 agent 的任务
title: "[ITER <n>][<module>] "
labels: iteration-task
---

## 迭代与来源
- 迭代：第 N 轮
- 来源变更请求/需求变更：Issue #___ / FR-___ / BR-___ / UC-___
- 负责模块/分支：`<frontend|core|workbench|agent>` / `dev/<module>`

## 任务内容
- 背景与目标：
- 需要完成的改动（范围）：
- 明确不做/禁止事项（如不改 `prototype/`、不越界改其他模块、不新增未批准依赖）：

## 验收标准与验证
- [ ] 界面影响：路由、共享组件、原型图号与版本、状态及批准记录、token、适配范围（不涉及须说明；缺稿或待复核暂停对应开发）：
- [ ] 视觉验收：同尺寸对照、交互证据及复核范围，按 docs/acceptance-gates.md#visual-gate 与功能分别判定：
- [ ] 功能验收标准（逐条可验证）：
- [ ] 必须运行的测试/门禁：
- [ ] 需要更新的文档/契约/迁移：
- [ ] 依赖/阻塞项：
- [ ] 截止时间/优先级：

## 交付方式
- 在 `dev/<module>` 开发并提交 PR `dev/<module> → main`
- PR 描述中引用本 Issue（`Refs #<issueno>` / `Closes #<issueno>`）
- 完成后由验收负责人评审合并并关闭本 Issue
