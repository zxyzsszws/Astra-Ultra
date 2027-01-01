package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.agent.AgentTestHarness.ScriptedLlmClient.ToolCall;
import com.astra.agent.run.AgentTraceEvent;
import com.astra.agent.run.AgentTraceType;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.runtime.AgentRuntime;
import com.astra.agent.runtime.LlmConnection;
import com.astra.agent.runtime.LlmMessage;
import com.astra.agent.runtime.LlmRequest;
import com.astra.agent.session.AgentContextRef;
import com.astra.agent.session.AgentContextRefType;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.session.MessageRole;
import com.astra.agent.skill.SkillView;
import com.astra.agent.tool.ToolName;
import com.astra.agent.view.AgentViews;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.core.api.AuditAction;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Runtime/Harness tests using a scripted Stub LLM, fake clock and Core/Workbench test doubles. */
class AgentRuntimeTest {
  private static void assertAllTraceSchemas(AgentTestHarness h, long runId) {
    List<AgentTraceEvent> events = h.events(runId);
    assertThat(events).isNotEmpty();
    for (AgentTraceEvent event : events) {
      TraceSchemaAssert.assertValid(event, h.json);
    }
    for (int i = 0; i < events.size(); i++) {
      assertThat(events.get(i).seq()).isEqualTo(i + 1);
    }
  }

  @Test
  void normalAnswerPersistsMessagesTraceAndAudit() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    h.llm.enqueueText("您好，", "这里是统一助手。");

    AgentViews.RunCreated created = h.startRun(session.id(), "请介绍一下系统");

    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.traceTypes(created.runId())).containsExactly(
        "run_started", "status", "text_delta", "text_delta", "text", "run_finished");
    assertAllTraceSchemas(h, created.runId());
    assertThat(h.run(created.runId()).stepCount()).isEqualTo(1);
    assertThat(h.run(created.runId()).outputMessageId()).isNotNull();

    AgentViews.RunDetail detail = h.runDetail(created.runId());
    assertThat(detail.run().status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(detail.toolCalls()).isEmpty();
    assertThat(detail.traceEvents()).hasSize(6);

    AgentViews.SessionDetail sessionDetail = h.chatService.getSessionDetail(
        h.core.requireCurrent(), session.id(), null);
    assertThat(sessionDetail.messages()).hasSize(2);
    assertThat(sessionDetail.messages().get(0).role()).isEqualTo(MessageRole.USER);
    assertThat(sessionDetail.messages().get(0).content()).isEqualTo("请介绍一下系统");
    assertThat(sessionDetail.messages().get(0).runId()).isNull();
    assertThat(sessionDetail.messages().get(1).role()).isEqualTo(MessageRole.ASSISTANT);
    assertThat(sessionDetail.messages().get(1).content()).isEqualTo("您好，这里是统一助手。");
    assertThat(sessionDetail.messages().get(1).runId()).isEqualTo(created.runId());
    assertThat(sessionDetail.runs()).extracting(AgentViews.RunSummary::id)
        .containsExactly(created.runId());
    assertThat(sessionDetail.nextBeforeMessageId()).isNull();

    assertThat(h.audits(AuditAction.AGENT_RUN_STARTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_RUN_FINISHED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_RUN_FINISHED).get(0).entry().result())
        .isEqualTo(com.astra.core.api.AuditService.Result.SUCCESS);
    assertThat(h.llm.callCount()).isEqualTo(1);
    LlmRequest request = h.llm.requests.get(0);
    assertThat(request.model()).isEqualTo("stub-model");
    assertThat(request.messages()).extracting(LlmMessage::role)
        .containsExactly(LlmMessage.Role.SYSTEM, LlmMessage.Role.USER);
    assertThat(h.llm.connections.get(0).apiKey()).isEqualTo(AgentTestHarness.API_KEY);
    assertThat(h.llm.connections.get(0).toString()).doesNotContain(AgentTestHarness.API_KEY);

    // Secret never appears in user-visible trace events or audit summaries.
    String traceJson = h.json.valueToTree(h.events(created.runId())).toString();
    assertThat(traceJson).doesNotContain(AgentTestHarness.API_KEY);
    for (AgentTestHarness.AuditRecord audit : h.core.audits) {
      assertThat(audit.entry().summary()).doesNotContain(AgentTestHarness.API_KEY);
    }
  }

  @Test
  void contextRefsAreResolvedServerSideAndUnauthorizedRefsAreRejected() {
    AgentTestHarness h = new AgentTestHarness();
    h.llm.enqueueText("已结合事件上下文回答。");
    AgentViews.Session session = h.newSession("事件分析",
        List.of(new AgentContextRef(AgentContextRefType.EVENT, AgentTestHarness.EVENT_ID)));

    AgentViews.RunCreated created = h.startRun(session.id(), "@this 请分析");

    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    String systemPrompt = h.llm.requests.get(0).messages().get(0).content();
    assertThat(systemPrompt).contains("YS-1102").contains("机房温度告警");
    assertThat(systemPrompt).doesNotContain("其他组内部消息");

    // Message 900 belongs to an unrelated conversation and must not be accepted as context.
    assertThatThrownBy(() -> h.startRun(session.id(), "读取不可见消息",
        List.of(new AgentContextRef(AgentContextRefType.MESSAGE, 900L)), null))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));

    // Conversation the user is not a member of.
    assertThatThrownBy(() -> h.newSession("越权", List.of(new AgentContextRef(
        AgentContextRefType.CONVERSATION, AgentTestHarness.OUTSIDER_CONVERSATION_ID))))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));

    // Admin cannot use business Agent endpoints even with a valid event id.
    h.core.switchTo(AgentTestHarness.USER_ADMIN);
    assertThatThrownBy(() -> h.startRun(session.id(), "管理员不应可用"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
  }

  @Test
  void readOnlyToolsExecuteAutomaticallyAndDraftReplyNeverSendsMessage() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession("只读工具", List.of());
    h.llm.enqueueToolCalls(
        new ToolCall("call-a", "analyze_event", "{\"eventId\":2,\"focus\":\"空调\"}"),
        new ToolCall("call-s", "summarize_conversation",
            "{\"conversationId\":4,\"messageIds\":[803,804],\"limit\":10}"),
        new ToolCall("call-d", "draft_reply", "{\"eventId\":2,\"purpose\":\"同步进展\"}"));
    h.llm.enqueueText("{\"summary\":\"故障\",\"sourceIds\":[803]}");
    h.llm.enqueueText("分析、总结和草稿均已完成。");

    AgentViews.RunCreated created = h.startWithEvidence(session.id(), "分析事件并起草回复");

    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertAllTraceSchemas(h, created.runId());
    List<com.astra.agent.run.ToolCall> calls = h.toolCalls.findByRunId(created.runId());
    assertThat(calls).hasSize(3);
    assertThat(calls).extracting(c -> c.toolName().wireName()).containsExactly(
        "analyze_event", "summarize_conversation", "draft_reply");
    assertThat(calls).allMatch(c -> c.readOnly() && c.status() == ToolCallStatus.SUCCEEDED);
    assertThat(calls).allMatch(c -> c.endedAt() != null);
    assertThat(h.core.sendCount).isZero();
    assertThat(calls.get(2).resultData()).containsKey("data").containsKey("refs");
    @SuppressWarnings("unchecked")
    var draftData = (java.util.Map<String, Object>) calls.get(2).resultData().get("data");
    assertThat(draftData).containsEntry("sent", false);
    assertThat(String.valueOf(draftData.get("draft"))).contains("YS-1102");

    // Tool results were fed back to the next model step, and only the six tools are declared.
    assertThat(h.llm.callCount()).isEqualTo(3);
    LlmRequest second = h.llm.requests.get(2);
    assertThat(second.messages()).extracting(LlmMessage::role)
        .contains(LlmMessage.Role.SYSTEM, LlmMessage.Role.USER, LlmMessage.Role.ASSISTANT,
            LlmMessage.Role.TOOL);
    assertThat(second.messages().stream().filter(m -> m.role() == LlmMessage.Role.TOOL))
        .hasSize(3);
    assertThat(h.llm.requests.get(0).tools()).extracting(t -> t.name())
        .containsExactly("analyze_event", "summarize_conversation", "draft_reply",
            "create_question", "create_task", "query_workbench");

    AgentViews.RunDetail detail = h.runDetail(created.runId());
    assertThat(detail.toolCalls()).hasSize(3);
    assertThat(detail.toolCalls().get(0).argumentsSummary()).contains("eventId=2")
        .contains("已指定分析重点").doesNotContain("空调");
    assertThat(detail.toolCalls()).allMatch(t -> t.approvalId() == null && t.expiresAt() == null);
    assertThat(h.traceTypes(created.runId())).contains(
        "tool_call", "tool_result", "text", "run_finished");
  }

  @Test
  void invalidToolArgumentsAndUnauthorizedToolReadAreRecordedAsFailedCalls() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession("工具失败", List.of());
    h.llm.enqueueToolCalls(
        new ToolCall("bad-args", "analyze_event", "{\"eventId\":999}"),
        new ToolCall("bad-conv", "summarize_conversation", "{\"conversationId\":5}"),
        new ToolCall("bad-json", "draft_reply", "not-json"));
    h.llm.enqueueText("部分工具执行失败，已说明原因。");

    AgentViews.RunCreated created = h.startRun(session.id(), "测试失败工具");

    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    List<com.astra.agent.run.ToolCall> calls = h.toolCalls.findByRunId(created.runId());
    assertThat(calls).hasSize(3);
    assertThat(calls).allMatch(c -> c.status() == ToolCallStatus.FAILED);
    assertThat(calls.get(0).errorMessage()).contains("不存在");
    assertThat(calls.get(1).errorMessage()).contains("无权");
    assertThat(calls.get(2).errorMessage()).contains("JSON");
    assertAllTraceSchemas(h, created.runId());
    assertThat(h.toolCalls.findByRunId(created.runId())).allMatch(c -> c.resultData() == null);
    // Failed read-only tool results are returned to the model and it continues.
    assertThat(h.llm.callCount()).isEqualTo(2);
  }

  @Test
  void skillWhitelistLimitsToolsAndDisabledSkillCannotStart() {
    AgentTestHarness h = new AgentTestHarness();
    h.core.switchTo(AgentTestHarness.USER_ADMIN);
    SkillView skill = h.skillService.create(h.core.requireCurrent(), "仅事件分析", "说明",
        "只使用事件分析工具", List.of("analyze_event"), true, "req_skill");
    h.core.switchTo(AgentTestHarness.USER_MAIN);
    h.llm.enqueueToolCall("denied", "create_task",
        "{\"eventId\":2,\"text\":\"未授权任务\",\"sourceMessageIds\":[]}");
    h.llm.enqueueText("该工具不在当前 Skill 允许范围内。");

    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = h.startRun(session.id(), "按技能处理", List.of(), skill.id());

    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.llm.requests.get(0).tools()).extracting(t -> t.name())
        .containsExactly("analyze_event");
    assertThat(h.llm.requests.get(0).messages().get(0).content())
        .contains("只使用事件分析工具");
    List<com.astra.agent.run.ToolCall> calls = h.toolCalls.findByRunId(created.runId());
    assertThat(calls).hasSize(1);
    assertThat(calls.get(0).status()).isEqualTo(ToolCallStatus.FAILED);
    assertThat(calls.get(0).errorMessage()).contains("Skill 允许列表");
    assertThat(h.workbench.taskCreates).isEmpty();
    assertAllTraceSchemas(h, created.runId());

    h.skillService.toggle(h.admin(), skill.id(), false, "req_toggle");
    assertThatThrownBy(() -> h.startRun(session.id(), "停用技能", List.of(), skill.id()))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.startRun(session.id(), "不存在技能", List.of(), 999L))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  void llmFailureRetriesOnceBeforeContentThenMarksRunFailed() {
    AgentTestHarness h = new AgentTestHarness();
    h.llm.enqueueFailure("LLM_UPSTREAM_ERROR", "上游异常", true);
    h.llm.enqueueFailure("LLM_UPSTREAM_ERROR", "上游异常", true);
    AgentViews.Session session = h.newSession();

    AgentViews.RunCreated created = h.startRun(session.id(), "触发模型失败");

    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.FAILED);
    assertThat(h.run(created.runId()).errorCode()).isEqualTo("LLM_UPSTREAM_ERROR");
    assertThat(h.llm.callCount()).isEqualTo(2);
    assertThat(h.traceTypes(created.runId())).contains("error", "run_finished");
    assertAllTraceSchemas(h, created.runId());
    AgentTraceEvent finished = h.events(created.runId()).get(h.events(created.runId()).size() - 1);
    assertThat(finished.payload().get("status")).isEqualTo("FAILED");
    assertThat(finished.payload().get("errorCode")).isEqualTo("LLM_UPSTREAM_ERROR");
    assertThat(h.audits(AuditAction.AGENT_RUN_FINISHED).get(0).entry().result())
        .isEqualTo(com.astra.core.api.AuditService.Result.FAILED);

    // New run in same session is allowed after failure.
    h.llm.enqueueText("重试成功");
    AgentViews.RunCreated second = h.startRun(session.id(), "再次尝试");
    assertThat(h.run(second.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
  }

  @Test
  void partialTextIsPreservedWhenStreamFailsAfterContent() {
    AgentTestHarness h = new AgentTestHarness();
    h.llm.enqueueEvents(new com.astra.agent.runtime.LlmStreamEvent.TextDelta("部分回答"),
        new com.astra.agent.runtime.LlmStreamEvent.Failed("LLM_UPSTREAM_ERROR", "中断", true));
    AgentViews.Session session = h.newSession();

    AgentViews.RunCreated created = h.startRun(session.id(), "测试中断");

    assertThat(h.llm.callCount()).isEqualTo(1);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.FAILED);
    assertThat(h.run(created.runId()).outputMessageId()).isNotNull();
    AgentTraceEvent finished = h.events(created.runId()).get(h.events(created.runId()).size() - 1);
    assertThat(finished.payload()).containsKey("errorCode");
    assertAllTraceSchemas(h, created.runId());
    AgentViews.SessionDetail detail = h.chatService.getSessionDetail(h.core.requireCurrent(),
        session.id(), null);
    assertThat(detail.messages()).extracting(AgentViews.Message::content)
        .containsExactly("测试中断", "部分回答");
    assertThat(detail.messages().get(1).runId()).isEqualTo(created.runId());
  }

  @Test
  void maxStepsAndTimeoutStopTheRunSafely() {
    AgentTestHarness h = new AgentTestHarness();
    h.properties.setMaxSteps(1);
    AgentViews.Session session = h.newSession();
    h.llm.enqueueToolCall("loop", "analyze_event", "{\"eventId\":2}");
    AgentViews.RunCreated maxed = h.startRun(session.id(), "步数用尽");
    assertThat(h.run(maxed.runId()).status()).isEqualTo(AgentRunStatus.FAILED);
    assertThat(h.run(maxed.runId()).errorCode()).isEqualTo("INTERNAL_ERROR");
    assertThat(h.run(maxed.runId()).errorMessage()).contains("最大执行步数");
    assertAllTraceSchemas(h, maxed.runId());

    AgentTestHarness timeout = new AgentTestHarness();
    timeout.properties.setRunTimeoutSeconds(0);
    AgentViews.Session timeoutSession = timeout.newSession();
    timeout.llm.enqueueText("不应被调用");
    AgentViews.RunCreated timedOut = timeout.startRun(timeoutSession.id(), "超时");
    assertThat(timeout.run(timedOut.runId()).status()).isEqualTo(AgentRunStatus.TIMEOUT);
    assertThat(timeout.run(timedOut.runId()).errorCode()).isEqualTo("TIMEOUT");
    assertThat(timeout.llm.callCount()).isZero();
    assertAllTraceSchemas(timeout, timedOut.runId());
    assertThat(timeout.traceTypes(timedOut.runId())).containsExactly(
        "run_started", "status", "error", "run_finished");
  }

  @Test
  void unknownToolRequestFailsRunWithoutCreatingToolCall() {
    AgentTestHarness h = new AgentTestHarness();
    h.llm.enqueueToolCall("unknown", "delete_everything", "{}");
    AgentViews.Session session = h.newSession();

    AgentViews.RunCreated created = h.startRun(session.id(), "非法工具");

    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.FAILED);
    assertThat(h.run(created.runId()).errorCode()).isEqualTo("VALIDATION_ERROR");
    assertThat(h.toolCalls.findByRunId(created.runId())).isEmpty();
    assertAllTraceSchemas(h, created.runId());
  }

  @Test
  void missingModelConfigFailsRunWithUpstreamError() {
    AgentTestHarness h = new AgentTestHarness();
    h.modelConfigs.clear();
    AgentViews.Session session = h.newSession();

    AgentViews.RunCreated created = h.startRun(session.id(), "无模型配置");

    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.FAILED);
    assertThat(h.run(created.runId()).errorCode()).isEqualTo("LLM_UPSTREAM_ERROR");
    assertThat(h.run(created.runId()).errorMessage()).contains("模型配置未完成");
    assertThat(h.llm.callCount()).isZero();
    assertAllTraceSchemas(h, created.runId());
  }

  @Test
  void rejectedExecutorReturnsBusyAndCleansUpCreatedRun() {
    AtomicInteger calls = new AtomicInteger();
    AgentTestHarness h = new AgentTestHarness(command -> {
      calls.incrementAndGet();
      throw new RejectedExecutionException("busy");
    });
    AgentViews.Session session = h.newSession();

    assertThatThrownBy(() -> h.startRun(session.id(), "繁忙"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.AGENT_BUSY));
    assertThat(h.runs.findBySessionId(session.id())).isEmpty();
    AgentViews.SessionDetail detail = h.chatService.getSessionDetail(h.core.requireCurrent(),
        session.id(), null);
    assertThat(detail.messages()).isEmpty();
    assertThat(calls).hasValue(1);
  }

  @Test
  void activeRunBlocksSecondRunAndCancelClosesPendingApproval() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    h.llm.enqueueToolCall("t", "create_question",
        "{\"title\":\"测试问题\",\"questionText\":\"是否处理？\",\"sourceMessageIds\":[]}");
    AgentViews.RunCreated active = h.startRun(session.id(), "创建问题");
    assertThat(h.run(active.runId()).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);

    assertThatThrownBy(() -> h.startRun(session.id(), "并发第二个请求"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.AGENT_RUN_ACTIVE));

    AgentViews.RunSummary cancelled = h.chatService.cancelRun(h.core.requireCurrent(),
        active.runId(), "req_cancel");
    assertThat(cancelled.status()).isEqualTo(AgentRunStatus.CANCELLED);
    assertThat(cancelled.endedAt()).isNotNull();
    com.astra.agent.run.ToolCall call = h.toolCalls.findByRunId(active.runId()).get(0);
    assertThat(call.status()).isEqualTo(ToolCallStatus.CANCELLED);
    var approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    assertThat(approval.decision()).isEqualTo(com.astra.agent.approval.ApprovalDecision.REJECTED);
    assertThat(approval.note()).contains("运行已取消");
    assertThat(h.traceTypes(active.runId())).contains("approval_decided", "run_finished");
    assertAllTraceSchemas(h, active.runId());
    assertThat(h.audits(AuditAction.AGENT_RUN_CANCELLED)).hasSize(1);
    assertThat(h.toolCalls.findByRunId(active.runId())).hasSize(1);
    assertThat(h.workbench.questionCreates).isEmpty();
    long cancelledApprovalId = approval.id();
    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(),
        cancelledApprovalId, "req_confirm_cancelled"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    assertThatThrownBy(() -> h.approvalService.reject(h.core.requireCurrent(),
        cancelledApprovalId, null, "req_reject_cancelled"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    assertThat(h.workbench.questionCreates).isEmpty();

    // Cancel is not repeatable after terminal state.
    assertThatThrownBy(() -> h.chatService.cancelRun(h.core.requireCurrent(), active.runId(),
        "req_cancel2"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.CONFLICT));
    // A new run is allowed after cancellation.
    h.llm.enqueueText("重新开始");
    AgentViews.RunCreated next = h.startRun(session.id(), "新的问题");
    assertThat(h.run(next.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
  }

  @Test
  void waitingApprovalPausesRunBudget() throws Exception {
    AgentTestHarness h = new AgentTestHarness();
    h.properties.setRunTimeoutSeconds(1);
    h.llm.enqueueToolCall("q", "create_question",
        "{\"title\":\"预算测试\",\"questionText\":\"是否继续？\",\"sourceMessageIds\":[]}");
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = h.startRun(session.id(), "等待审批");
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    long approvalId = h.approvals.findByToolCallId(call.id()).orElseThrow().id();

    // Longer than the 1 second run timeout: waiting time must not consume the run budget.
    Thread.sleep(1150L);
    h.llm.enqueueText("审批后继续完成");
    AgentViews.ApprovalResult result = h.approvalService.confirm(h.core.requireCurrent(),
        approvalId, "req_confirm");

    assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.workbench.questionCreates).hasSize(1);
  }

  @Test
  void equivalentFailedCallsStopAtThreeAndPublishOneReplayableTerminalPair() {
    List<Runnable> jobs = new java.util.ArrayList<>();
    AgentTestHarness h = new AgentTestHarness(jobs::add);
    h.llm.enqueueToolCall("a", "analyze_event", "{\"eventId\":999,\"focus\":\"进展\"}");
    h.llm.enqueueToolCall("b", "analyze_event", "{\"focus\":\"进展\", \"eventId\":999}");
    h.llm.enqueueToolCall("c", "analyze_event", "{\"eventId\":999.0,\"focus\":\" 进展 \"}");
    h.llm.enqueueToolCall("never", "create_task", "{\"eventId\":2,\"text\":\"不应执行\"}");
    long id = h.startRun(h.newSession().id(), "分析").runId();
    List<AgentTraceEvent> live = new java.util.ArrayList<>();
    try (var subscription = h.eventBus.subscribe(id, live::add)) {
      jobs.get(0).run();
    }
    assertThat(h.llm.callCount()).isEqualTo(3);
    assertThat(h.run(id).stepCount()).isEqualTo(3);
    assertThat(h.toolCalls.findByRunId(id)).hasSize(3)
        .allMatch(call -> call.status() == ToolCallStatus.FAILED);
    assertThat(h.workbench.taskCreates).isEmpty();
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.runDetail(id).run().status()).isEqualTo(AgentRunStatus.FAILED);
    assertThat(h.runDetail(id).run().errorCode()).isEqualTo("INTERNAL_ERROR");
    assertThat(h.runDetail(id).run().errorMessage()).isEqualTo("工具重复失败，已停止执行");
    assertThat(h.traceTypes(id)).containsOnlyOnce("error", "run_finished")
        .endsWith("tool_result", "error", "run_finished");
    var last = live.subList(live.size() - 2, live.size());
    assertThat(last.get(0).payload()).isEqualTo(java.util.Map.of("code", "INTERNAL_ERROR",
        "message", "工具重复失败，已停止执行", "retryable", false));
    assertThat(last.get(1).payload()).isEqualTo(java.util.Map.of("status", "FAILED",
        "errorCode", "INTERNAL_ERROR"));
    assertThat(h.traces.replay(id, last.get(0).seq() - 1)).isEqualTo(last);
    assertThat(h.audits(AuditAction.AGENT_RUN_FINISHED)).hasSize(1);
    assertAllTraceSchemas(h, id);
  }

  @Test
  void successfulReadsIncludingEmptyWindowsResetTheFailureStreak() {
    AgentTestHarness h = new AgentTestHarness();
    for (String args : List.of("999", "900", "803", "999", "900", "804")) {
      h.llm.enqueueToolCall("read", "summarize_conversation",
          "{\"conversationId\":4,\"messageIds\":[" + args + "]}");
      if (args.equals("803") || args.equals("804")) {
        h.llm.enqueueText("{\"summary\":\"成功\",\"sourceIds\":[" + args + "]}");
      }
    }
    h.llm.enqueueText("已读取两条");
    long id = h.startWithEvidence(h.newSession().id(), "总结").runId();
    assertThat(h.run(id).stepCount()).isEqualTo(7);
    assertThat(h.run(id).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    h.clock.advance(java.time.Duration.ofDays(90));
    for (int i = 0; i < 4; i++) {
      h.llm.enqueueToolCall("empty", "summarize_conversation",
          "{\"conversationId\":4,\"timeRange\":7}");
    }
    h.llm.enqueueText("范围内无可见消息");
    id = h.startWithEvidence(h.newSession().id(), "近七天").runId();
    assertThat(h.run(id).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.toolCalls.findByRunId(id)).hasSize(4)
        .allMatch(c -> c.status() == ToolCallStatus.SUCCEEDED);
  }

  @Test
  void cancellationAndTimeoutWinAtThirdToolResult() {
    for (boolean cancel : List.of(true, false)) {
      List<Runnable> jobs = new java.util.ArrayList<>();
      AgentTestHarness h = new AgentTestHarness(jobs::add);
      for (int i = 0; i < 3; i++) {
        h.llm.enqueueToolCall("bad", "analyze_event", "{}");
      }
      long id = h.startRun(h.newSession().id(), "分析").runId();
      try (var subscription = h.eventBus.subscribe(id, event -> {
        if (event.type() == AgentTraceType.TOOL_RESULT && h.llm.callCount() == 3) {
          if (cancel) {
            h.chatService.cancelRun(h.core.requireCurrent(), id, "cancel");
          } else {
            h.properties.setRunTimeoutSeconds(0);
          }
        }
      })) {
        jobs.get(0).run();
      }
      assertThat(h.run(id).status()).isEqualTo(cancel ? AgentRunStatus.CANCELLED : AgentRunStatus.TIMEOUT);
      assertThat(h.traceTypes(id)).containsOnlyOnce("run_finished").endsWith("run_finished");
      assertThat(h.run(id).errorMessage()).isNotEqualTo("工具重复失败，已停止执行");
    }
  }

  @Test
  void upstreamFailureTextNeverReachesHistoryTracesOrAudit() {
    AgentTestHarness h = new AgentTestHarness();
    h.llm.enqueueFailure("LLM_UPSTREAM_ERROR", "私有推理 " + AgentTestHarness.API_KEY, false);
    long id = h.startRun(h.newSession().id(), "分析").runId();
    assertThat(h.runDetail(id).run().errorMessage()).isEqualTo("模型服务暂时不可用");
    assertThat(h.events(id).toString() + h.core.audits)
        .doesNotContain("私有推理", AgentTestHarness.API_KEY);
  }
}
