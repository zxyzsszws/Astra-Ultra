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
