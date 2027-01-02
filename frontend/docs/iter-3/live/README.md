# Iter 3 · PR #64 真实联调记录

2027-01-02 · 公共基线 `43c55f8e8f0b39aa2c727f92e362b3863ccc36e4` · 受测前端 `a12fa3898b78dbb87cb79edcd632d447312932a7`。对应[验收要求](https://github.com/zxyzsszws/Astra-Ultra/pull/64#issuecomment-8281237370)，此前两项 S1 已由验收负责人复验通过。

## 公共 main 实测结果

Chrome 通过 Vite preview 访问 Vue 生产构建，代理到本机 Spring Boot prod。MySQL 8.4.6 使用一次性空库，经 Flyway V1～V3 迁移。仅装入合成账号、群、消息、事件和问题。不拦截业务请求，不使用模型替身，不接入校园网部署。Redis 健康检查已关闭，本机未验证 Redis、Nginx 或真实模型。

- **#51**　双栏比例 42% 调到 44%，打开消息、工作台、事件和通讯录，切换后刷新保留四个标签、活动页及比例。[刷新恢复 1440×900](tabs-refresh-restored-1440.jpg)。390 像素时曾出现三个短标题都被截断，修复后逐个检查文字宽度，整页无横向溢出。[窄屏业务 390×900](tabs-mobile-business-390.jpg) · [窄屏 Agent 390×900](tabs-mobile-agent-390.jpg)。
- **#55**　群 5 撤销成员资格后，发送返回 404，未产生消息。所属行、消息节点、编辑器消失，刷新仍拒绝。恢复成员行的原 ID 和时间后重新可读。[撤权刷新 1440×900](tabs-membership-revoked-refresh-1440.jpg) · [恢复权限 1440×900](tabs-membership-restored-1440.jpg)。
- **#55 工作台**　两种尺寸均通过。按合成样本调整归属后，与我相关 1、其他可见 1、全部 2、待处理 1。“我的任务”命中事件 2 的任务 31，与其他可见取交集为 0。“待我回复”命中事件 3 的问题 8。撤权后只剩事件 2。脚本最终恢复原归属。
- **#59 已验证部分**　从已登录的浏览器上下文请求 `GET /api/workbench/events/overviews?eventIds=3,2,999`，按序返回 3、2，撤权后只返回 2。事件、问题、会话和消息均可在页面手动选择。撤权后逐项核对候选接口及总数，群 5、事件 3、问题 8、消息 804 不再返回。未通过模型生成事件卡片。
- **#60**　从会话相关事项进入事件，定位来源并返回，选择证据后就地答复。浏览器首次提交 `POST /api/workbench/replies` 返回 200 且 `deduplicated=false`，使用同一身份、请求体和幂等键重放，返回 200、`deduplicated=true` 且消息 ID 不变。两次请求后重新读库，再从成功提示定位新消息并返回事件。

| 尺寸 | 群 / 问题 / 原消息 | 新消息 | 状态 | 新增消息 / 答复 / 去重行 |
|---|---|---|---|---|
| 1440×900 | 4 / 7 / 803 | 805 | OPEN → REPLIED | 1 / 1 / 1 |
| 1024×900 | 5 / 8 / 804 | 806 | OPEN → REPLIED | 1 / 1 / 1 |

复查两张概览均为 `replyCount=1`、`awaitingReply=[]`。本次覆盖同键串行重放，未执行并发压测。

## 截图

| 页面 | 1440×900 | 1024×900 |
|---|---|---|
| 工作台分类与计数 | [1440](work-all-1440.jpg) | [1024](work-all-1024.jpg) |
| 待我回复 | [1440](work-awaiting-1440.jpg) | [1024](work-awaiting-1024.jpg) |
| 我的任务 | [1440](work-tasks-1440.jpg) | [1024](work-tasks-1024.jpg) |
| 问题候选 | [1440](work-candidates-1440.jpg) | [1024](work-candidates-1024.jpg) |
| 四类手选上下文 | [1440](work-context-1440.jpg) | [1024](work-context-1024.jpg) |
| 撤权后可见范围 | [1440](work-revoked-1440.jpg) | [1024](work-revoked-1024.jpg) |
| 来源定位 | [1440](iter3-source-message-1440.jpg) | [1024](iter3-source-message-1024.jpg) |
| 原位答复及重放后状态 | [1440](iter3-inline-reply-replayed-1440.jpg) | [1024](iter3-inline-reply-replayed-1024.jpg) |
| 答复消息定位 | [1440](iter3-reply-message-location-1440.jpg) | [1024](iter3-reply-message-location-1024.jpg) |

## 复跑

按[隔离环境说明](../../issue-16/README.md)配置本机 MySQL、合成账号密码、独立 JWT 与模型加密密钥。仅对专用空库 `127.0.0.1:13316/astra_live` 运行。Spring prod 监听 127.0.0.1:8080。构建后从 frontend 运行 `node --dns-result-order=ipv4first node_modules/vite/bin/vite.js preview --host 127.0.0.1 --port 14173 --strictPort`。本轮不用启动 LLM 服务。依次执行以下五组，全部通过。两条 reply 流程分别消耗一条 OPEN 问题，再次完整复跑需新建隔离环境。

```sh
node scripts/live/run.mjs 1440 tabs
node scripts/live/run.mjs 1440 filters
node scripts/live/run.mjs 1024 filters
node scripts/live/run.mjs 1440 reply
node scripts/live/run.mjs 1024 reply
```

[分类、概览及候选](../../../scripts/live/iter3-filters.mjs) · [落库与幂等断言](../../../scripts/live/iter3-reply.mjs) · [布局与撤权](../../../scripts/live/iter3-tabs.mjs)

## 自动化与待验事项

- `node scripts/tokens.mjs --check`、`npm run verify` 通过。46 个操作、116 个模型、418 个引用，ESLint、39 个文件 308 项单测、类型检查及构建均通过。
- `npm run test:e2e -- --workers=3` 最终 81/81 通过，业务 REST/SSE 使用测试替身。此前全量运行 80/81，登录后默认页可能提前消耗 SSE 单次事件。改为在目标会话直达恢复登录态，两条 SSE 场景双尺寸各重复 5 次共 20/20 通过。
- `GET /api/workbench/candidates?type=EVENT` 和 `type=QUESTION` 实际 200，但未用的可选字段返回 null。按 OpenAPI 应省略这些字段。两条前端测试先失败后通过，处理仅限工作台候选的五个可选字段，保留必填字段和类型检查。请 Workbench 核对序列化。
- **待 #62**　无运行时 `GET /api/agent/runs/active` 实际 400 `VALIDATION_ERROR`，契约预期 200 且 data 为 null。摘要范围与进度、实际运行中的上下文传递、事件卡片生成、可编辑审批最终参数与审计在当前公共 main 上仍待验证。未转 Ready。

## Agent #62 独立快照补验

[Agent #62](https://github.com/zxyzsszws/Astra-Ultra/pull/62) 更新后，单独构建 `1ee20689cce2ccc32abd24ca05f05c5d541b50a5` 的后端，包含公共基线 43c55f8，未合入前端分支。前端脚本提交 `d0df15b2f3e0f0c52a994d0a6afd54fb6eb04d27`，Vue 产品构建与上面相同。使用同一个隔离库，沿用问题答复后的两条群 4 消息。仅模型端为本地 Stub，真实执行 Spring prod、SSE、权限检查、审批、任务写入与审计。未使用外部模型。

1. 无活跃运行时，`GET /api/agent/runs/active` 在该快照上返回 200、`data=null`。手选事件 2、群 4、消息 803，三项上下文与数据库 `agent_run.context_refs` 一致。
2. 对群 4 执行 ALL 摘要。页面显示覆盖完整，2/2，后台摘要工具成功。等待审批时修改任务说明，刷新恢复审批和编辑内容，二次确认前任务数不变。
3. 核对浏览器最终请求与 `approved_arguments` 完全相同，原始提案保留。每次运行只新增一个任务，所属事件、负责人及正文和批准值一致。页面显示真实工作台概览。审批、创建、执行三条成功审计各一次，审批摘要列出 text，审计摘要及 detail 未包含原稿或修改后的正文。

| 尺寸 | 运行 / 创建工具调用 / 任务 ID | 刷新后 | 确认前 | 执行后 |
|---|---|---|---|---|
| 1440×900 | 4 / 8 / 36 | [编辑恢复](agent-edit-1440.jpg) | [最终参数](agent-final-arguments-1440.jpg) | [已完成及概览](agent-result-1440.jpg) |
| 1024×900 | 5 / 10 / 37 | [编辑恢复](agent-edit-1024.jpg) | [最终参数](agent-final-arguments-1024.jpg) | [已完成及概览](agent-result-1024.jpg) |

复跑时先执行上面的五组测试，保持数据库不变，将后端切换为上述独立快照。运行 `node scripts/live/llm.mjs`，再分别执行 `node scripts/live/run.mjs 1440 agent3` 和 `node scripts/live/run.mjs 1024 agent3`。脚本会在隔离库设置本机模型地址。表中 ID 包含调试时的先前运行，检查以本次动态 ID 和写入增量为准。首次跟踪确认响应超时，查库发现业务已成功，后续监听请求并以运行终态、真实落库和审计判定，未重放首次确认。

仅为独立快照结果，公共主干合入后需复验。未验证外部模型质量、1,500 条长会话或压力场景，#32、#38 仍由验收负责人独立验收。
