# astra-workbench

工作台模块负责事件协同读模型、问题/任务查询、答复编排与个人待办。模块只访问 `wb_*` 表；消息、会话成员和用户资料均通过 `astra-core` 的公开 `api` 接口获取，不读取其他模块的 Mapper、Entity 或表。

## Iter 3 公开查询端口

包名：`com.astra.workbench.api.WorkbenchQueryService`。原有 `analyzeEvent`、`requireQuestion` 保持不变；新增方法带 fail-closed 默认实现，生产实现由 `WorkbenchQueryServiceImpl` 覆盖，既有测试替身无需补空实现。

```java
Page queryWorkbench(CurrentUser actor, Criteria criteria);
List<EventOverview> eventOverviews(CurrentUser actor, List<Long> eventIds);

record Criteria(String type, String filter, String quickFilter, String q, int page, int pageSize) {}
record Fact(String type, long id, String code, Long eventId, String title, String status) {}
record Counts(int mine, int other, int all, int pending) {}
record Page(List<Fact> items, int page, int pageSize, long total, Counts counts) {}
record AwaitingQuestion(long id, String title) {}
record EventOverview(long eventId, String code, String title, String conversationName,
                     String ownerName, String progressSummary, String nextStep,
                     OffsetDateTime updatedAt, int questionCount, int replyCount, int taskCount,
                     int completedTaskCount, List<AwaitingQuestion> awaitingReply) {}
```

- `queryWorkbench` 支持 `EVENT / QUESTION / TASK`、`mine / other / all`、`awaitingReply / myTasks`、关键词和分页。`EVENT` 每个事件一条；`QUESTION` 逐条包含事件内问题；`TASK` 归属事件且 `eventId` 必为可见父事件。`QUESTION.eventId` 仅在父事件可见时返回，独立问题或父事件不可见时为 `null`。
- `eventOverviews` 每批只接受 1..20 个唯一正整数事件 ID，按输入顺序返回可见子集；不存在或不可见项省略。重复、空批、越界或非法 ID 返回 400；管理员与停用账号返回 403。
- `counts` 在可见性、关键词和快捷条件过滤后、分类与分页前按行计数；`total` 和 `items` 在分类过滤后、分页前计算。快捷条件与分类、关键词取交集。
- `awaitingReply` 仅本人负责且状态为 `OPEN / REOPENED / PARTIAL` 的问题；`myTasks` 仅本人负责且未完成任务。详情返回全部可见任务，包含本人已完成任务。
- 事件概览与详情共用可见数据计算：`updatedAt` 取可见事件、证据消息、可见问题时间、可见答复和可见任务的最大更新时间，不读取隐藏问题/答复数量；`questionCount`、`replyCount`、`taskCount`、`completedTaskCount` 和 `awaitingReply` 均先裁剪再统计。任务只归属事件，不根据相同来源消息推断任务与问题的从属关系。
- 问题详情、来源与答复逐项裁剪；答复按 `createdAt`、`id` 升序；隐藏父事件的问题仍可按独立问题打开。事件详情 `sources` 汇总进展、问题、答复、任务和证据引用的全部可见消息。

## Iter 3 REST 入口

- `GET /api/workbench/events?filter=&quickFilter=&q=&page=&pageSize=`：保留三分类、搜索和分页，新增快捷条件；事件行返回全部 `matchedQuestionIds` / `matchedTaskIds`。
- `GET /api/workbench/candidates?type=EVENT|QUESTION&q=&page=&pageSize=`：事件按编号、标题和可见进展搜索，问题按编号、标题和正文搜索，逐条返回事件内问题并裁剪不可见父事件。
- `GET /api/workbench/events/overviews?eventIds=2,7`：批量概览。
- 旧有 `GET /api/workbench/items/{itemType}/{itemId}`、会话相关问题、`POST /api/workbench/replies` 和个人待办接口保持兼容。问题答复使用已有可写目标会话，校验引用证据属于目标会话；重复提交按幂等返回，事务失败不留下消息、答复、状态或审计半成品。
- 答复重放不跳过校验：Core 返回去重结果后，在调用方事务内以当前读（`FOR SHARE`）核对 `wb_question_reply` 的原绑定，并取问题最新状态后再次复核可见性。真实缺失、空问题关联与绑定不一致仍返回 409；不拆外层事务、不改隔离级别、不跨读 Core 表。

## 验证

在工作台模块变更后，于 `backend/` 执行：

```powershell
mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify
```

无 Docker 的本地环境可先用 `mvn -B verify` 做单测/编译自检，但不能替代容器门禁证据。

答复编排新增 `WorkbenchReplyMysqlTest`（7 项，仅在 `-Dastra.containers=true` 时运行）：在 MySQL 8 默认 `REPEATABLE-READ` 下覆盖有键/无键同参四并发、同键异参 409、普通回复四并发、顺序重放、非成员/管理员/停用账号/隐藏问题权限、以及审计失败后的消息、去重、答复、状态与审计整体回滚。并发用例用事务同步屏障确保四个请求均先建立旧快照，并按 Core #67 的当前读语义与提交后释放时序调用真实 `MessageCommandImpl`。
