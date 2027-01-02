package com.astra.agent;

import static com.astra.agent.session.AgentContextRefType.*;
import static org.assertj.core.api.Assertions.*;

import com.astra.agent.session.AgentContextRef;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.web.AgentRequests;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class Iter3AgentTest {
  private static final List<AgentContextRef> MIXED = List.of(new AgentContextRef(EVENT, 2),
      new AgentContextRef(QUESTION, 20), new AgentContextRef(MESSAGE, 803),
      new AgentContextRef(CONVERSATION, 4));

  @Test
  void overviewBatchesRespectTwentyUniqueEventsAndRevocation() {
    var h = new AgentTestHarness();
    var refs = new java.util.ArrayList<AgentContextRef>();
    for (long id = 21; id >= 1; id--) {
      h.workbench.events.put(id, new com.astra.workbench.api.WorkbenchQueryService.Event(
          id, "E" + id, "事件", "测试", "跟进", List.of(), List.of(), List.of()));
      refs.add(new AgentContextRef(EVENT, id));
    }
    assertThatThrownBy(() -> h.newSession("超限", refs)).isInstanceOf(BusinessException.class);
    assertThat(h.workbench.overviewBatches).isEmpty();
    var twenty = refs.subList(0, 20);
    var session = h.newSession("批量", twenty);
    assertThat(h.workbench.overviewBatches).containsExactly(twenty.stream().map(AgentContextRef::id).toList());
    assertThat(h.workbench.analyses).isZero();
    h.workbench.events.remove(12L);
    assertThatThrownBy(() -> h.startRun(session.id(), "引用已撤权")).isInstanceOf(BusinessException.class);
    assertThat(h.llm.requests).isEmpty();
    assertThat(h.messages.findBySessionId(session.id())).isEmpty();
  }

  @Test
  void explicitlyClearingReplacesAllFourTypes() {
    var h = new AgentTestHarness();
    var session = h.newSession("四类", MIXED);
    h.llm.enqueueToolCall("q", "query_workbench", "{\"type\":\"TASK\"}");
    h.llm.enqueueText("ok");
    var first = h.startRun(session.id(), "清除", List.of(), null);
    assertThat(h.run(first.runId()).contextRefs()).isEmpty();
    assertThat(h.sessions.findById(session.id()).orElseThrow().contextRefs()).isEmpty();
    assertThat(h.llm.requests.get(0).tools()).hasSize(6);
    assertThat(h.events(first.runId()).toString()).contains("eventId=2", "T-010");
  }

  @Test
  void nullIsNotOmission() throws Exception {
    var json = new AgentTestHarness().json;
    assertThat(json.readValue("{\"content\":\"a\"}", AgentRequests.CreateAgentRunRequest.class)
        .contextRefs()).isNull();
    assertThatThrownBy(() -> json.readValue("{\"content\":\"a\",\"contextRefs\":null}",
        AgentRequests.CreateAgentRunRequest.class)).isInstanceOf(java.io.IOException.class);
  }

  @Test
  void userOwnsOnlyOneActiveRun() {
    var h = new AgentTestHarness(task -> {});
    var one = h.newSession();
    var two = h.newSession();
    h.startRun(one.id(), "一");
    assertThatThrownBy(() -> h.startRun(two.id(), "二"))
        .isInstanceOfSatisfying(BusinessException.class,
            e -> assertThat(e.code()).isEqualTo(ErrorCode.AGENT_RUN_ACTIVE));
    assertThat(h.messages.findBySessionId(two.id())).isEmpty();
  }

  @Test
  void eventStillVisibleDoesNotRevealRevokedEvidenceInHistory() {
    var h = new AgentTestHarness();
    var actor = h.core.requireCurrent();
    var session = h.newSession("事件", List.of(new AgentContextRef(EVENT, 2)));
    h.llm.enqueueToolCall("analyze", "analyze_event", "{\"eventId\":2}");
    h.llm.enqueueText("证据的旧结论");
    long id = h.startRun(session.id(), "分析").runId();
    assertThat(h.run(id).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    var e = h.workbench.events.get(2L);
    h.workbench.events.put(2L, new com.astra.workbench.api.WorkbenchQueryService.Event(
        e.id(), e.code(), e.title(), "", "", e.questions(), e.tasks(), List.of(803L)));
    assertThatThrownBy(() -> h.chatService.requireOwnedRun(actor, id)).isInstanceOf(BusinessException.class);
    assertThat(h.chatService.getSessionDetail(actor, session.id(), null).toString())
        .doesNotContain("证据的旧结论");
    h.llm.enqueueText("重新分析");
    h.startRun(session.id(), "重新分析");
    assertThat(h.llm.requests.get(2).messages().toString()).doesNotContain("证据的旧结论");
  }

  @Test
  void replayOfPreviousDecisionCannotResumeNewApproval() {
    var h = new AgentTestHarness();
    var actor = h.core.requireCurrent();
    h.llm.enqueueToolCall("one", "create_task", "{}");
    h.llm.enqueueToolCall("two", "create_task", "{}");
    h.llm.enqueueText("完成");
    long id = h.startRun(h.newSession().id(), "两个任务").runId();
    var first = h.approvals.findByToolCallId(h.toolCalls.findByRunId(id).get(0).id()).orElseThrow();
    var params = Map.<String, Object>of("eventId", 2, "text", "甲", "sourceMessageIds", List.of());
    h.approvalService.confirm(actor, first.id(), params, "first");
    h.approvalService.confirm(actor, first.id(), params, "retry");
    assertThat(h.run(id).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);
    assertThat(h.llm.callCount()).isEqualTo(2);
    var second = h.approvals.findByToolCallId(h.toolCalls.findByRunId(id).get(1).id()).orElseThrow();
    h.approvalService.reject(actor, second.id(), null, "reject");
    assertThat(h.workbench.taskCreates).hasSize(1);
    assertThat(h.run(id).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
  }

  @Test
  void finalAnswerCountsAgainstSixteenStepsIncludingBeforeApproval() {
    for (int reads : List.of(14, 15)) {
      var h = new AgentTestHarness();
      var actor = h.core.requireCurrent();
      h.properties.setMaxSteps(99);
      for (int i = 0; i < reads; i++) {
        h.llm.enqueueToolCall("read" + i, "query_workbench", "{\"type\":\"TASK\"}");
      }
      h.llm.enqueueToolCall("write", "create_task", "{}");
      h.llm.enqueueText("回答");
      long id = h.startRun(h.newSession().id(), "查询后提议任务").runId();
      long call = h.toolCalls.findByRunId(id).get(reads).id();
      h.approvalService.reject(actor, h.approvals.findByToolCallId(call).orElseThrow().id(), "", "reject");
      assertThat(h.llm.callCount()).isEqualTo(16);
      assertThat(h.run(id).stepCount()).isEqualTo(16);
      assertThat(h.run(id).status()).isEqualTo(reads == 14 ? AgentRunStatus.SUCCEEDED : AgentRunStatus.FAILED);
    }
  }

  @Test
  void restartReleasesLostWorkerButKeepsPendingApproval() {
    var h = new AgentTestHarness(task -> {});
    var session = h.newSession();
    var run = h.startRun(session.id(), "排队");
    h.runtime.recoverInterruptedRuns();
    assertThat(h.chatService.active(h.core.requireCurrent())).isNull();
    assertThat(h.run(run.runId()).status()).isEqualTo(AgentRunStatus.FAILED);
    var waiting = new AgentTestHarness();
    waiting.llm.enqueueToolCall("pending", "create_question", "{}");
    var paused = waiting.startRun(waiting.newSession().id(), "问题");
    waiting.runtime.recoverInterruptedRuns();
    assertThat(waiting.chatService.active(waiting.core.requireCurrent()).id()).isEqualTo(paused.runId());
    assertThat(waiting.workbench.questionCreates).isEmpty();
  }

  @Test
  void missingTaskParametersPauseWithoutGuessing() {
    var h = new AgentTestHarness();
    h.llm.enqueueToolCall("task", "create_task", "{\"text\":\"处理\"}");
    var run = h.startRun(h.newSession().id(), "任务", MIXED, null);
    assertThat(h.run(run.runId()).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);
    assertThat(h.workbench.taskCreates).isEmpty();
    var owner = h.core.requireCurrent();
    var call = h.toolCalls.findByRunId(run.runId()).get(0);
    var id = h.approvals.findByToolCallId(call.id()).orElseThrow().id();
    assertThat(h.chatService.active(owner).id()).isEqualTo(run.runId());
    var response = new org.springframework.mock.web.MockHttpServletResponse();
    var pending = h.controller.pendingApproval(id, null, response).data();
    assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
    assertThat(pending.missingFields()).containsExactly("eventId", "sourceMessageIds");
    assertThatThrownBy(() -> h.approvalService.pending(h.core.users.get(9L), id))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> h.approvalService.confirm(owner, id, "legacy"))
        .isInstanceOf(BusinessException.class);
    for (var bad : List.<Map<String, Object>>of(
        Map.of("title", "错分支", "questionText", "正文", "sourceMessageIds", List.of()),
        Map.of("eventId", 2, "text", " ", "sourceMessageIds", List.of()),
        Map.of("eventId", 2, "text", "a", "sourceMessageIds", List.of(900)),
        Map.of("eventId", 2, "text", "a", "sourceMessageIds", List.of(803, 803)),
        Map.of("eventId", 2, "text", "a", "sourceMessageIds", List.of(), "actorId", 9),
        Map.of("eventId", 2, "text", "a", "sourceMessageIds", List.of(), "dueText", "2027-02-29"))) {
      assertThatThrownBy(() -> h.approvalService.confirm(owner, id, bad, "bad"))
          .isInstanceOf(BusinessException.class);
      assertThat(h.approvalService.pending(owner, id).expiresAt()).isEqualTo(pending.expiresAt());
    }
    String text = "修改".repeat(250);
    h.llm.enqueueText("已执行");
    var edited = Map.<String, Object>of("eventId", 2, "text", text, "sourceMessageIds", List.of(804, 803));
    h.approvalService.confirm(owner, id, edited, "approve");
    h.approvalService.confirm(owner, id, Map.of("eventId", 2L, "text", text,
        "sourceMessageIds", List.of(803L, 804L)), "retry");
    assertThatThrownBy(() -> h.approvalService.confirm(owner, id,
        Map.of("eventId", 2, "text", "不同", "sourceMessageIds", List.of()), "conflict"))
        .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT));
    assertThat(h.workbench.taskCreates).singleElement()
        .satisfies(c -> assertThat(c.command().text()).isEqualTo(text));
    assertThat(h.chatService.active(owner)).isNull();
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().arguments()).containsEntry("text", "处理");
    assertThat(h.approvals.findById(id).orElseThrow().approvedArguments()).containsEntry("text", text);
    assertThat(h.runDetail(run.runId()).toolCalls().get(0).changedFields())
        .containsExactly("eventId", "sourceMessageIds", "text");
    assertThat(h.events(run.runId()).toString()).doesNotContain(text);
  }

  @Test
  void guessedVisibleIdsAreRejectedAndRevokedHistoryCannotBeReplayed() {
    var h = new AgentTestHarness();
    h.llm.enqueueToolCall("guess", "create_task", "{\"eventId\":2}");
    h.llm.enqueueText("请选择事件");
    long id = h.startRun(h.newSession().id(), "编号2").runId();
    assertThat(h.toolCalls.findByRunId(id).get(0).errorMessage()).contains("禁止猜测");
    var session = h.newSession("历史", MIXED);
    h.llm.enqueueText("旧回答");
    var run = h.startRun(session.id(), "提问");
    h.core.messages.remove(803L);
    assertThatThrownBy(() -> h.runDetail(run.runId())).isInstanceOf(BusinessException.class);
    assertThat(h.chatService.getSessionDetail(h.core.requireCurrent(), session.id(), null)
        .messages().toString()).doesNotContain("旧回答");
  }
}
