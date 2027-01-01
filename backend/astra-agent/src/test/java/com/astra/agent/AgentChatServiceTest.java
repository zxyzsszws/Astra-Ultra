package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.agent.session.AgentContextRef;
import com.astra.agent.session.AgentContextRefType;
import com.astra.agent.session.AgentMessage;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.session.MessageRole;
import com.astra.agent.view.AgentViews;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.core.api.AuditAction;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;

/** Session history, run creation guards, pagination, ownership and deletion. */
class AgentChatServiceTest {
  @Test
  void sessionListPaginationOrderAndValidation() {
    AgentTestHarness h = new AgentTestHarness();
    var s1 = h.newSession("第一个", List.of());
    h.clock.advance(Duration.ofMinutes(1));
    var s2 = h.newSession("第二个", List.of());
    h.clock.advance(Duration.ofMinutes(1));
    var s3 = h.newSession("第三个", List.of());

    var page1 = h.chatService.listSessions(h.core.requireCurrent(), 1, 2);
    assertThat(page1.total()).isEqualTo(3);
    assertThat(page1.page()).isEqualTo(1);
    assertThat(page1.pageSize()).isEqualTo(2);
    assertThat(page1.items()).extracting(AgentViews.Session::id)
        .containsExactly(s3.id(), s2.id());
    var page2 = h.chatService.listSessions(h.core.requireCurrent(), 2, 2);
    assertThat(page2.items()).extracting(AgentViews.Session::id).containsExactly(s1.id());
    var page3 = h.chatService.listSessions(h.core.requireCurrent(), 3, 2);
    assertThat(page3.items()).isEmpty();
    assertThat(page3.total()).isEqualTo(3);

    // Another user's sessions are not listed.
    assertThat(h.chatService.listSessions(h.core.users.get(AgentTestHarness.USER_OUTSIDER), 1, 20)
        .items()).isEmpty();

    assertThatThrownBy(() -> h.chatService.listSessions(h.core.requireCurrent(), 0, 20))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.chatService.listSessions(h.core.requireCurrent(), 1, 0))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.chatService.listSessions(h.core.requireCurrent(), 1, 101))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.chatService.listSessions(h.admin(), 1, 20))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
  }

  @Test
  void createSessionNormalizesTitleDeduplicatesRefsAndValidatesLimits() {
    AgentTestHarness h = new AgentTestHarness();
    var blank = h.chatService.createSession(h.core.requireCurrent(), "   ", null, "req_blank");
    assertThat(blank.title()).isEqualTo("新会话");
    assertThat(blank.contextRefs()).isEmpty();
    assertThat(h.audits(AuditAction.AGENT_SESSION_CREATED)).hasSize(1);

    AgentContextRef event = new AgentContextRef(AgentContextRefType.EVENT, AgentTestHarness.EVENT_ID);
    AgentContextRef question = new AgentContextRef(AgentContextRefType.QUESTION,
        AgentTestHarness.QUESTION_ID);
    var session = h.chatService.createSession(h.core.requireCurrent(), "  带上下文  ",
        List.of(event, question, event), "req_refs");
    assertThat(session.title()).isEqualTo("带上下文");
    assertThat(session.contextRefs()).containsExactly(event, question);

    assertThatThrownBy(() -> h.chatService.createSession(h.core.requireCurrent(),
        "x".repeat(201), List.of(), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    List<AgentContextRef> tooMany = new ArrayList<>();
    for (int i = 0; i < 21; i++) {
      tooMany.add(new AgentContextRef(AgentContextRefType.MESSAGE, 1000L + i));
    }
    assertThatThrownBy(() -> h.chatService.createSession(h.core.requireCurrent(), "too many",
        tooMany, "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.chatService.createSession(h.core.requireCurrent(), "bad ref",
        List.of(new AgentContextRef(AgentContextRefType.EVENT, 999L)), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.chatService.createSession(h.admin(), "admin", List.of(), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.chatService.createSession(null, "no user", List.of(), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.UNAUTHORIZED));
  }

  @Test
  void sessionDetailPaginatesFiftyMessagesAndExposesRelatedRuns() {
    AgentTestHarness h = new AgentTestHarness();
    var session = h.newSession("分页", List.of());
    // 55 messages total; each id in the in-memory repository is sequential.
    OffsetDateTime base = OffsetDateTime.now(h.clock);
    for (int i = 0; i < 55; i++) {
      h.messages.insert(new AgentMessage(0, session.id(), MessageRole.USER, "m" + i, null,
          List.of(), base.plusSeconds(i)));
    }

    var latest = h.chatService.getSessionDetail(h.core.requireCurrent(), session.id(), null);
    assertThat(latest.messages()).hasSize(50);
    assertThat(latest.messages().get(0).content()).isEqualTo("m5");
    assertThat(latest.messages().get(49).content()).isEqualTo("m54");
    assertThat(latest.nextBeforeMessageId()).isEqualTo(latest.messages().get(0).id());

    var older = h.chatService.getSessionDetail(h.core.requireCurrent(), session.id(),
        latest.nextBeforeMessageId());
    assertThat(older.messages()).hasSize(5);
    assertThat(older.messages().get(0).content()).isEqualTo("m0");
    assertThat(older.messages().get(4).content()).isEqualTo("m4");
    assertThat(older.nextBeforeMessageId()).isNull();

    assertThatThrownBy(() -> h.chatService.getSessionDetail(h.core.requireCurrent(),
        session.id(), 0L))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.chatService.getSessionDetail(h.core.requireCurrent(), 999L, null))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.NOT_FOUND));
    assertThatThrownBy(() -> h.chatService.getSessionDetail(
        h.core.users.get(AgentTestHarness.USER_OUTSIDER), session.id(), null))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));

    // A real run's messages are linked by runId and its run summary is included.
    var runSession = h.newSession("运行关联", List.of());
    h.llm.enqueueText("ok");
    var created = h.startRun(runSession.id(), "hello");
    var detail = h.chatService.getSessionDetail(h.core.requireCurrent(), runSession.id(), null);
    assertThat(detail.messages()).hasSize(2);
    assertThat(detail.messages().get(1).runId()).isEqualTo(created.runId());
    assertThat(detail.runs()).extracting(AgentViews.RunSummary::id)
        .containsExactly(created.runId());
    assertThat(detail.runs().get(0).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(detail.runs().get(0).endedAt()).isNotNull();
  }

  @Test
  void createRunValidatesInputInheritsSessionContextAndEnforcesOwnership() {
    AgentTestHarness h = new AgentTestHarness();
    var session = h.newSession("上下文", List.of(
        new AgentContextRef(AgentContextRefType.EVENT, AgentTestHarness.EVENT_ID)));

    assertThatThrownBy(() -> h.startRun(session.id(), "   "))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.startRun(session.id(), "x".repeat(501)))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    // Switch to outsider: cannot start a run in the main user's session.
    h.core.switchTo(AgentTestHarness.USER_OUTSIDER);
    assertThatThrownBy(() -> h.startRun(session.id(), "越权运行"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.startRun(999L, "不存在会话"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.NOT_FOUND));
    h.core.switchTo(AgentTestHarness.USER_MAIN);

    // Session context is inherited when the run request omits contextRefs.
    h.llm.enqueueText("继承上下文");
    var inherited = h.startRun(session.id(), "请分析");
    assertThat(inherited.sessionId()).isEqualTo(session.id());
    assertThat(h.llm.requests.get(0).messages().get(0).content()).contains("YS-1102");
    assertThat(h.run(inherited.runId()).contextRefs())
        .containsExactly(new AgentContextRef(AgentContextRefType.EVENT, AgentTestHarness.EVENT_ID));

    // Explicit run context overrides session context and updates session refs for next time.
    AgentContextRef question = new AgentContextRef(AgentContextRefType.QUESTION,
        AgentTestHarness.QUESTION_ID);
    h.llm.enqueueText("问题上下文");
    var overridden = h.startRun(session.id(), "只看问题", List.of(question), null);
    assertThat(h.run(overridden.runId()).contextRefs()).containsExactly(question);
    assertThat(h.llm.requests.get(1).messages().get(0).content()).contains("Q-101");
    assertThat(h.chatService.getSessionDetail(h.core.requireCurrent(), session.id(), null)
        .session().contextRefs()).containsExactly(question);
    assertThat(h.runDetail(inherited.runId()).run().status()).isEqualTo(AgentRunStatus.SUCCEEDED);

    // Run ownership for detail and SSE-like service access.
    assertThatThrownBy(() -> h.chatService.requireOwnedRun(
        h.core.users.get(AgentTestHarness.USER_OUTSIDER), inherited.runId()))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.runDetail(999L))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.NOT_FOUND));
    assertThatThrownBy(() -> h.chatService.getRunDetail(h.admin(), inherited.runId()))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
  }

  @Test
  void deleteSessionRequiresNoActiveRunAndRemovesAllOwnedData() {
    AgentTestHarness h = new AgentTestHarness();
    var session = h.newSession("待删除", List.of());
    h.llm.enqueueToolCall("t", "create_question",
        "{\"title\":\"待审批\",\"questionText\":\"?\",\"sourceMessageIds\":[]}");
    var created = h.startRun(session.id(), "创建问题");
    long runId = created.runId();
    assertThat(h.run(runId).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);

    assertThatThrownBy(() -> h.chatService.deleteSession(
        h.core.users.get(AgentTestHarness.USER_OUTSIDER), session.id(), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.chatService.deleteSession(h.core.requireCurrent(), session.id(),
        "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.CONFLICT));

    long toolCallId = h.toolCalls.findByRunId(runId).get(0).id();
    long approvalId = h.approvals.findByToolCallId(toolCallId).orElseThrow().id();
    h.chatService.cancelRun(h.core.requireCurrent(), runId, "req_cancel");
    h.chatService.deleteSession(h.core.requireCurrent(), session.id(), "req_delete");

    assertThat(h.sessions.findById(session.id())).isEmpty();
    assertThat(h.messages.findBySessionId(session.id())).isEmpty();
    assertThat(h.runs.findBySessionId(session.id())).isEmpty();
    assertThat(h.traceEvents.findByRunId(runId)).isEmpty();
    assertThat(h.toolCalls.findByRunId(runId)).isEmpty();
    assertThat(h.approvals.findById(approvalId)).isEmpty();
    assertThat(h.audits(AuditAction.AGENT_SESSION_DELETED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_SESSION_DELETED).get(0).entry().requestId())
        .isEqualTo("req_delete");
    assertThatThrownBy(() -> h.chatService.deleteSession(h.core.requireCurrent(), session.id(),
        "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.NOT_FOUND));
  }

  @Test
  void deferredRunningRunCanBeCancelledBeforeWorkerExecutes() {
    DeferredExecutor deferred = new DeferredExecutor();
    AgentTestHarness h = new AgentTestHarness(deferred);
    var session = h.newSession("运行中取消", List.of());
    h.llm.enqueueText("不会执行");

    var created = h.startRun(session.id(), "长任务");
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.RUNNING);

    // Active run is included on the first page of session detail.
    var detail = h.chatService.getSessionDetail(h.core.requireCurrent(), session.id(), null);
    assertThat(detail.runs()).extracting(AgentViews.RunSummary::id).contains(created.runId());

    assertThatThrownBy(() -> h.startRun(session.id(), "第二个任务"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.AGENT_RUN_ACTIVE));

    // Owner-only guard.
    assertThatThrownBy(() -> h.chatService.cancelRun(
        h.core.users.get(AgentTestHarness.USER_OUTSIDER), created.runId(), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    var cancelled = h.chatService.cancelRun(h.core.requireCurrent(), created.runId(), "req_c");
    assertThat(cancelled.status()).isEqualTo(AgentRunStatus.CANCELLED);
    assertThat(h.traceTypes(created.runId())).containsExactly("run_finished");

    // Worker task runs later, sees terminal status, and does not call the LLM or add events.
    assertThat(deferred.tasks()).hasSize(1);
    deferred.runAll();
    assertThat(h.llm.callCount()).isZero();
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.CANCELLED);
    assertThat(h.traceTypes(created.runId())).containsExactly("run_finished");

    // After cancellation session deletion succeeds; cancelled run is not active.
    h.chatService.deleteSession(h.core.requireCurrent(), session.id(), "req_del");
    assertThat(h.sessions.findById(session.id())).isEmpty();
  }

  static final class DeferredExecutor implements Executor {
    private final List<Runnable> queue = new ArrayList<>();

    @Override
    public void execute(Runnable command) {
      queue.add(command);
    }

    List<Runnable> tasks() {
      return queue;
    }

    void runAll() {
      List<Runnable> copy = new ArrayList<>(queue);
      queue.clear();
      copy.forEach(Runnable::run);
    }
  }
}
