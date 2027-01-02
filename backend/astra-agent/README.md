# Astra Agent 运行说明

## 工作台上下文与分析

服务端验证最多 20 个引用的可见性。事件由 `WorkbenchQueryService.eventOverviews` 按输入顺序去重、每批最多 20 个查询。缺失或撤权时拒绝使用旧内容。模型上下文先列出 eventId、questionId、conversationId、messageId 和对应业务编号，再在 4000 字符内补充详情。消息同时标注所属会话。业务编号仅供展示，例如 XM-1143 对应的 eventId 可以是 38，禁止从编号推算主键。

`query_workbench` 由 Spring 注入 `WorkbenchQueryService`，直接调用 `queryWorkbench(actor, criteria)`。`EVENT`、`QUESTION`、`TASK` 共用工作台的分类、快捷条件、关键词与分页。`counts` 为分类和分页前的统计，`total` 为分类后的匹配数。引用取自返回的授权事实；TASK 必须有可见父事件，QUESTION 的父事件不可见时仅返回问题引用。回看时重新校验子项和父事件，禁止从回答文本生成引用。

analyze_event 接收正整数 eventId、questionId，至少提供一个。模型端保留简单 object schema，参数说明标注二选一或同时提供，服务端继续执行校验和权限检查。结果中的 evidenceMessageIds 是可见证据消息的内部 ID。EventContextTest 用 Stub 从实际请求读取主键，运行真实工具并核对第二轮模型输入。

analyze_event 和 draft_reply 的模型转录各限 4000 个 UTF-16 单元。长事件标记 PARTIAL，优先保留内部 ID、进展和下一步，再补放得下的完整问题、任务及引用和证据消息 ID。草稿优先保留正文。正文过长时传实际前缀并标记 draftTruncated，保留未发送状态，能容纳的证据条目与其引用一同传入。裁剪仅作用于模型转录。

在 backend 目录执行容器门禁。

```powershell
mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify
```

## Iter 3 运行与审批

未指定 Skill 时模型可见六个工具，指定后仅可使用已启用 Skill 的白名单。`contextRefs` 省略时继承，`[]` 清空，非空时替换；运行按用户互斥。`GET /api/agent/runs/active` 返回本人活跃运行或 `null`。使用 `afterSeq` 重连；主动停止走 cancel。单实例启动时清理失去执行者的运行，保留等待本人处理的审批。

写入可提交缺字段的提案。本人通过 `GET /api/agent/approvals/{approvalId}` 读取 `proposed`、`missingFields` 和到期时间。确认传 `{"arguments":{...}}` 的完整版本；省略请求体仅用于完整有效的原提案。批准版本与决定一起保存，执行时再次校验。确认后用工具状态判断业务结果；同参重放不重复写入，异参冲突。历史只展示脱敏摘要和变更字段名。

Skill 名称 1～80 字、说明可省略且最多 500 字、模板 1～10000 字，按 Unicode 码点计数。名称和模板不能全为空白。空白名单不开放任何工具，已有 Skill 保持原授权。

## 最终事件选集（#73，OpenAPI 0.4.1）

`astra.agent.answer-items-enabled` 默认 `false`，只控制新输出。混用期间保持关闭。先发布能同时读取缺省、空数组和非空选集的前端，验证实时与历史解析，确认旧页面全部刷新或退出，验收负责人确认后才允许设为 `true`。回滚时先关闭新输出，保留能读取新历史的服务端和前端。历史不补卡、不重新请求模型。

只读事件回答使用同一 Run。工具返回的 `tool_result.refs` 只供执行过程查看。筛选和正文请求都不开放工具，各占一个外层步骤，共用原有时间、取消和 16 步上限。筛选只在内存中使用短引用，来源必须与查询时和复核时的事件关联相符。正文按句检查后推送。成功消息、终态和审计在同一事务内提交，订阅者在提交后收到终态。

### 可复现样例

在 `backend` 运行 `mvn -B -pl astra-agent -am -Dtest=AnswerSelectionTest -Dsurefire.failIfNoSpecifiedTests=false test`。下例为测试数据，编号仅用于核对接口；请勿在生产环境记录模型请求或正文。

1. `sevenCandidatesTwoActionsAndIdenticalReplay` 问「我先处理哪两件，按截止时间排？」。`query_workbench` 返回 7 个事件。第 1、5 件由他人负责，第 2、4、7 件已完成。第 3、6 件本人未完成，截止时间分别为 15:00、16:00。第 3 件的第 3 条证据是「备件已到，更换后交给同事复测。」。
2. Stub 筛选输出 `{"items":[{"eventRef":"e3","sources":["m9"]},{"eventRef":"e6","sources":["e6"]}]}`。正文请求只收到已核验的两件事项、所选依据、提问和范围。共 3 次请求，含首次工具规划。
3. `seq=4` 是 7 个候选，`seq=5,6` 是正文增量。以下是通过 Controller 从 `afterSeq=6` 回放的最后两帧：

```text
id: 7
event: text
data: {"runId":1,"seq":7,"type":"text","payload":{"text":"先在15:00前更换接线盒，交给同事复测。再在16:00前核对夜班交接记录。","messageId":2},"createdAt":"2026-12-28T10:00:00+08:00"}

id: 8
event: run_finished
data: {"runId":1,"seq":8,"type":"run_finished","payload":{"status":"SUCCEEDED","messageId":2,"answerItems":[{"event":{"type":"EVENT","id":103,"code":"YS-103"},"sources":[{"ref":{"type":"MESSAGE","id":509,"code":"M-509"},"label":"运维一组 · 王运维 · 14:33"}]},{"event":{"type":"EVENT","id":106,"code":"YS-106"},"sources":[{"ref":{"type":"EVENT","id":106,"code":"YS-106"},"label":"核对夜班交接记录"}]}]},"createdAt":"2026-12-28T10:00:00+08:00"}
```

4. 用同一用户比较实时终态、`afterSeq=7` 和 `GET /api/agent/runs/{runId}` 最后一帧。前端仅按 103、106 的顺序取概览，首卡展开。撤去消息 509 的访问权后，第 7 帧提示「部分引用已不可访问，原回答已隐藏。」，第 8 帧只剩 106。再撤去 106 时省略 `answerItems`。原序号与时间不变。只有完整查询确认无匹配时返回 `[]`，这时无需获取概览。分页未完且未选中时只说明范围。
5. `ProductionApprovalMysqlTest.answerSelectionCommitsWithMessageBeforePublishingAndRechecksStoredLinks` 使用真实 Core、Workbench、Spring、MySQL 和 Stub 模型。订阅回调通过独立连接核对已提交消息和选集；仅变更证据关联后检查历史裁剪，再停用账号检查拒绝读取。运行方式见上方容器门禁。

## 全文会话摘要

`summarize_conversation` 一次只处理一个可读 `conversationId`。`range` 默认北京时间 `TODAY`，另支持 `YESTERDAY`、`LAST_7_DAYS`、`LAST_30_DAYS`、`DATE_RANGE`（`fromDate` 和 `toDate` 均含当天）、`ALL`。指定 `messageIds` 时独立按集合读取，去重、整批验证可见性和会话归属。`limit` 仅控制分页大小（1～100）。分页沿用 Core 不透明游标，读完后按时间、ID 升序处理。空窗不扩查。

`status.progress` 报告 READ、MAP、REDUCE、FINAL。按 UTF-8 字节保守估算输入上限，扣除指令、封装与输出预算后拆分全文。内部请求禁用工具；逐批验证来源，归并仅能引用子批次的有效来源。`tool_result.coverage` 记录 COMPLETE、EMPTY 或 PARTIAL；部分结果不触发写入。每批在输出前发生瞬时错误最多重试一次。单次摘要串行归并，独立执行池最多两个线程、队列容量 8。

`astra.agent` 的模块默认值：`max-steps=16`（含最终回答）、`run-timeout-seconds=120`、`summary-timeout-seconds=900`、`summary-context-tokens=8192`、`summary-max-calls=2048`。审批等待独立计时 10 分钟。部署时核对应用层覆盖值和模型容量。`FullSummaryTest` 采用 4096 上下文的固定 2026-11 夹具，按 Stub 收到的请求重组 1,500 条正文并逐级检查归并关系；`ConversationSummaryTest` 覆盖快照、时间窗、断线、取消、撤权和累计预算。

### 生产链路验证

- 两套审批 MySQL 容器均由 Flyway 从空库执行 `astra-app/src/main/resources/db/migration` 下的正式迁移，验证 V3 `approved_arguments` 为可空 JSON。Agent 模块仅在测试作用域复用工程已有的 `flyway-core` 和 `flyway-mysql`。迁移、验证或列检查失败即测试失败。
- 范围读取直接调用 `MessageQuery.visiblePage`。指定消息使用 `findVisible`。分页中断的独立反例验证 PARTIAL、禁止扩大范围和禁止写入。
- `ProductionApprovalMysqlTest` 使用真实 Core、Workbench 和持久化实现，模型使用 Stub。覆盖三类工作台查询、四类上下文、双窗口互斥、编辑确认、并发与重放、批准提交后撤权、失败回滚及脱敏审计。

`ProductionApprovalMysqlTest.stableCoreSummarizesEveryC005Message` 在隔离 MySQL 中导入 `database/02_seed_sample.sql`，以 U002 读取 C005 的 2026 年 11 月消息。用 SQL 升序基准核对 15 页、1,500 条实际送入 Stub 的完整正文、顺序、来源、同批重试及归并关系，要求持久化覆盖结果为 COMPLETE。可在 `backend` 目录单独运行：

```powershell
mvn -B -pl astra-agent -am "-Dtest=ProductionApprovalMysqlTest#stableCoreSummarizesEveryC005Message" "-Dsurefire.failIfNoSpecifiedTests=false" "-Dastra.containers=true" "-Dapi.version=1.43" test
```

## 连续失败的终止条件

同一轮连续执行期间，工具名、规范化参数和失败原因连续三次相同即停止。按调用计数，同一步的多次调用也依次计入。参数比较忽略对象键顺序、可空字段的 null、字符串两端空白和等值数字的表示差异。对同一会话的 messageIds 整批不可访问，改变猜测 ID、批量大小或查询选项均不算进展。成功（含空窗口和正常分批读取）、不同失败及审批挂起都会中断原计数。总步数仍受 maxSteps 限制。

第三次 tool_result 后检查取消与超时，再在运行锁和事务内条件更新 RUNNING → FAILED、记录审计和轨迹。error 的 code 为 INTERNAL_ERROR，retryable 为 false，message 和历史 run.errorMessage 均为「工具重复失败，已停止执行」。run_finished 的 status 为 FAILED，errorCode 为 INTERNAL_ERROR。模型上游失败统一提示「模型服务暂时不可用」，不透传第三方报错。

AgentRuntimeTest、AgentSseTest 和 ProductionApprovalMysqlTest 覆盖失败恢复、提前停止、实时与回放轨迹及数据库回读。
