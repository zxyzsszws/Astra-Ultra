# P0 已合入成果归档 · 2026-12-31

基线：[main@9434bb3](https://github.com/zxyzsszws/Astra-Ultra/tree/9434bb3e648ca8d563bcf074a5f7965eb19aab7b)。代码、契约和设计均可按该提交追溯。日常工作看[现行门禁与交接摘要](../../acceptance-gates.md#9-基线核验记录)。本页记录截至该提交的交付事实，未签署发布放行。

## 已合入内容

| 范围 | 交付内容 | PR |
|---|---|---|
| 工程与部署 | 公共工程、容器验证、Compose 样例导入、按需开放局域网访问 | [#11](https://github.com/zxyzsszws/Astra-Ultra/pull/11)、[#27](https://github.com/zxyzsszws/Astra-Ultra/pull/27)、[#42](https://github.com/zxyzsszws/Astra-Ultra/pull/42) |
| UC-01～03 | 认证、通讯录、会话消息、提及、引用、实时通知和发送幂等 | [#22](https://github.com/zxyzsszws/Astra-Ultra/pull/22)、[#25](https://github.com/zxyzsszws/Astra-Ultra/pull/25) |
| UC-04 | 工作台查询、事件与独立问题详情、来源、答复、个人待办 | [#24](https://github.com/zxyzsszws/Astra-Ultra/pull/24#issuecomment-8208442255) |
| UC-05～07 | Agent 对话、流式轨迹、事件分析、会话总结、回复草拟、创建问题和任务的本人审批 | [#6](https://github.com/zxyzsszws/Astra-Ultra/pull/6#issuecomment-8209774578) |
| UC-08 | 用户管理、审计、公共 Skill 和模型配置 | [#26](https://github.com/zxyzsszws/Astra-Ultra/pull/26#issuecomment-8216411364)、[#6](https://github.com/zxyzsszws/Astra-Ultra/pull/6) |
| 前端集成 | 登录、固定导航、工作台首页、消息、通讯录、Agent 弹窗及管理页面 | [#10](https://github.com/zxyzsszws/Astra-Ultra/pull/10#issuecomment-8220494117) |
| ITER 2 及同期修复 | 群聊提及、单聊名称、失败原因展示、事件上下文、摘要预算和重复失败终止 | [#44](https://github.com/zxyzsszws/Astra-Ultra/pull/44)、[#46](https://github.com/zxyzsszws/Astra-Ultra/pull/46)、[#45](https://github.com/zxyzsszws/Astra-Ultra/pull/45#issuecomment-8252508422)、[#47](https://github.com/zxyzsszws/Astra-Ultra/pull/47#issuecomment-8252706398) |

## 验证范围与遗留项

- [前端集成 CI](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/52745168454) 记录 238 项单测、38 项浏览器用例通过；[Agent 审批 CI](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/52676665480/job/163020530772) 记录 78 项通过，含 18 项 MySQL 容器测试。各数字仅适用于相应 PR 版本。
- [#47 合入前 CI](https://github.com/zxyzsszws/Astra-Ultra/actions/runs/52955940223) 三项通过。归档时未重新执行测试。G5 仍需项目整体验收，包含普通弹窗默认 Skill、创建问题单的浏览器流程与真实模型联调核对。
- [#32](https://github.com/zxyzsszws/Astra-Ultra/issues/32#issuecomment-8252726635) 仍开放：摘要单次最多读取 100 条，跨页完整性待验证。[#38](https://github.com/zxyzsszws/Astra-Ultra/issues/38#issuecomment-8244922230) 为开放的上下文选择变更请求。

## 早期记录

[工程及样例库核验](baseline.md) · [G1 报告与早期评审](g1-review.md) · [ITER 1 任务草稿](iter-1-drafts.md)。其中的待办和评审意见反映记录当日状态，不能直接作为当前任务清单。
