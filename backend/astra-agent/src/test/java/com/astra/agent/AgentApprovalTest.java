package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.agent.approval.ApprovalDecision;
import com.astra.agent.approval.ToolApproval;
import com.astra.agent.run.AgentTraceEvent;
import com.astra.agent.run.AgentTraceType;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.view.AgentViews;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** Approval state machine: owner-only, idempotent, conflicting directions, TTL and execution safety. */
class AgentApprovalTest {
  private static void assertAllTraceSchemas(AgentTestHarness h, long runId) {
    for (var event : h.events(runId)) {
      TraceSchemaAssert.assertValid(event, h.json);
    }
  }

  private static AgentViews.RunCreated startQuestionApproval(AgentTestHarness h,
                                                            AgentViews.Session session) {
    h.llm.enqueueToolCall("cq-1", "create_question",
        "{\"eventId\":2,\"title\":\"空调保修\",\"questionText\":\"压缩机是否在保修期内？\","
            + "\"assigneeId\":8,\"sourceMessageIds\":[803]}");
    return h.startWithEvidence(session.id(), "帮我创建问题单");
  }

  private static AgentViews.RunCreated startTaskApproval(AgentTestHarness h,
                                                          AgentViews.Session session) {
    h.llm.enqueueToolCall("ct-1", "create_task",
        "{\"eventId\":2,\"text\":\"联系厂家更换压缩机\",\"ownerId\":8,"
            + "\"dueText\":\"2026-12-30\",\"sourceMessageIds\":[803,804]}");
    return h.startWithEvidence(session.id(), "帮我创建任务");
  }

  @Test
  void confirmExecutesWriteToolOnceAndSameDirectionReplayIsIdempotent() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);

    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    assertThat(call.status()).isEqualTo(ToolCallStatus.PENDING_APPROVAL);
    assertThat(call.readOnly()).isFalse();
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    assertThat(approval.pending()).isTrue();
    assertThat(approval.userId()).isEqualTo(AgentTestHarness.USER_MAIN);
    assertThat(approval.expiresAt()).isEqualTo(h.clock.instant()
        .atZone(h.clock.getZone()).toOffsetDateTime().plusMinutes(10));
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.traceTypes(created.runId())).containsExactly(
        "run_started", "status", "tool_call", "approval_required");

    h.llm.enqueueText("问题单已创建完成。");
    AgentViews.ApprovalResult confirmed = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_approve");

    assertThat(confirmed.decision()).isEqualTo(ApprovalDecision.APPROVED);
    assertThat(confirmed.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(confirmed.message()).isEqualTo("执行成功");
    assertThat(confirmed.decidedAt()).isNotNull();
    assertThat(h.workbench.questionCreates).hasSize(1);
    assertThat(h.workbench.questionCreates.get(0).actorId())
        .isEqualTo(AgentTestHarness.USER_MAIN);
    assertThat(h.workbench.questionCreates.get(0).command().eventId())
        .isEqualTo(AgentTestHarness.EVENT_ID);
    assertThat(h.workbench.questionCreates.get(0).command().assigneeId())
        .isEqualTo(AgentTestHarness.USER_MAIN);
    assertThat(h.workbench.events.get(AgentTestHarness.EVENT_ID).questions())
        .extracting(q -> q.code()).contains("Q-101");
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.traceTypes(created.runId())).containsExactly(
        "run_started", "status", "tool_call", "approval_required", "approval_decided",
        "tool_result", "text_delta", "text", "run_finished");
    assertAllTraceSchemas(h, created.runId());
    assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED).get(0).actorId())
        .isEqualTo(AgentTestHarness.USER_MAIN);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED).get(0).entry().result())
        .isEqualTo(com.astra.core.api.AuditService.Result.SUCCESS);
    assertThat(h.audits(AuditAction.AGENT_RUN_FINISHED)).hasSize(1);

    // Same direction replay returns the original decision and never re-executes the tool.
    int traceCount = h.events(created.runId()).size();
    AgentViews.ApprovalResult replay = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_approve_again");
    assertThat(replay.decision()).isEqualTo(ApprovalDecision.APPROVED);
    assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(replay.decidedAt()).isEqualTo(confirmed.decidedAt());
    assertThat(h.workbench.questionCreates).hasSize(1);
    assertThat(h.events(created.runId())).hasSize(traceCount);
    assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED)).hasSize(1);

    // Conflicting direction after approval is rejected with the documented error.
    assertThatThrownBy(() -> h.approvalService.reject(h.core.requireCurrent(), approval.id(),
        "反悔", "req_reject_late"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    assertThat(h.workbench.questionCreates).hasSize(1);

    AgentViews.RunDetail detail = h.runDetail(created.runId());
    assertThat(detail.toolCalls()).hasSize(1);
    assertThat(detail.toolCalls().get(0).status()).isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(detail.toolCalls().get(0).approvalId()).isEqualTo(approval.id());
    assertThat(detail.toolCalls().get(0).expiresAt()).isEqualTo(approval.expiresAt());
    assertThat(detail.toolCalls().get(0).argumentsSummary()).contains("eventId=2")
        .contains("处理人=8");
  }

  @Test
  void rejectMarksApprovalRejectedAndToolRejectedWithoutWriting() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startTaskApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();

    h.llm.enqueueText("已取消创建任务。");
    AgentViews.ApprovalResult rejected = h.approvalService.reject(h.core.requireCurrent(),
        approval.id(), "  不需要了  ", "req_reject");

    assertThat(rejected.decision()).isEqualTo(ApprovalDecision.REJECTED);
    assertThat(rejected.toolStatus()).isEqualTo(ToolCallStatus.REJECTED);
    assertThat(rejected.message()).isEqualTo("已取消执行");
    assertThat(rejected.decidedAt()).isNotNull();
    assertThat(h.workbench.taskCreates).isEmpty();
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.traceTypes(created.runId())).containsExactly(
        "run_started", "status", "tool_call", "approval_required", "approval_decided",
        "tool_result", "text_delta", "text", "run_finished");
    assertAllTraceSchemas(h, created.runId());
    ToolApproval stored = h.approvals.findById(approval.id()).orElseThrow();
    assertThat(stored.decision()).isEqualTo(ApprovalDecision.REJECTED);
    assertThat(stored.note()).isEqualTo("不需要了");
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.REJECTED);
    assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).isEmpty();

    // The resumed model sees the rejection result.
    var toolMessage = h.llm.requests.get(1).messages().stream()
        .filter(m -> m.role() == com.astra.agent.runtime.LlmMessage.Role.TOOL).findFirst()
        .orElseThrow();
    assertThat(toolMessage.content()).contains("工具未执行").doesNotContain("不需要了");

    // Replay same rejection is idempotent; opposite decision conflicts.
    int traceCount = h.events(created.runId()).size();
    AgentViews.ApprovalResult replay = h.approvalService.reject(h.core.requireCurrent(),
        approval.id(), "再次取消", "req_reject_again");
    assertThat(replay.decision()).isEqualTo(ApprovalDecision.REJECTED);
    assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.REJECTED);
    assertThat(replay.decidedAt()).isEqualTo(rejected.decidedAt());
    assertThat(h.events(created.runId())).hasSize(traceCount);
    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "req_confirm_late"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    assertThat(h.workbench.taskCreates).isEmpty();
  }

  @Test
  void scheduledExpiryRejectsApprovalCancelsToolAndResumesRun() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();

    h.clock.advanceMinutes(9);
    assertThat(h.approvalService.expirePending()).isZero();
    h.clock.advance(Duration.ofMinutes(1));
    h.llm.enqueueText("审批已过期，未执行创建。");

    assertThat(h.approvalService.expirePending()).isEqualTo(1);

    assertThat(h.workbench.questionCreates).isEmpty();
    ToolApproval stored = h.approvals.findById(approval.id()).orElseThrow();
    assertThat(stored.decision()).isEqualTo(ApprovalDecision.REJECTED);
    assertThat(stored.note()).contains("过期");
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.CANCELLED);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.traceTypes(created.runId())).containsExactly(
        "run_started", "status", "tool_call", "approval_required", "approval_decided",
        "tool_result", "text_delta", "text", "run_finished");
    assertAllTraceSchemas(h, created.runId());
    var decided = h.events(created.runId()).stream()
        .filter(e -> e.type() == com.astra.agent.run.AgentTraceType.APPROVAL_DECIDED).findFirst()
        .orElseThrow();
    assertThat(decided.payload().get("decision")).isEqualTo("REJECTED");
    assertThat(decided.payload().get("toolStatus")).isEqualTo("CANCELLED");
    assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).isEmpty();

    // Confirm/reject after expiry returns 409.
    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "req_late_confirm"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    assertThatThrownBy(() -> h.approvalService.reject(h.core.requireCurrent(), approval.id(),
        null, "req_late_reject"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    assertThat(h.approvalService.expirePending()).isZero();
  }

  @Test
  void confirmAtExpiryExpiresInPlaceAndReturnsConflict() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startTaskApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    h.clock.advanceMinutes(10);

    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "req_confirm_at_expiry"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    assertThat(h.workbench.taskCreates).isEmpty();
    assertThat(h.approvals.findById(approval.id()).orElseThrow().decision())
        .isEqualTo(ApprovalDecision.REJECTED);
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.CANCELLED);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertAllTraceSchemas(h, created.runId());
  }

  @Test
  void onlyRunOwnerCanDecideAndNonBusinessActorsAreForbidden() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    ToolApproval approval = h.approvals.findByToolCallId(
        h.toolCalls.findByRunId(created.runId()).get(0).id()).orElseThrow();

    CurrentUser outsider = h.core.users.get(AgentTestHarness.USER_OUTSIDER);
    assertThatThrownBy(() -> h.approvalService.confirm(outsider, approval.id(), "req_out"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.approvalService.reject(outsider, approval.id(), null, "req_out2"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.approvalService.confirm(h.admin(), approval.id(), "req_admin"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));

    assertThat(h.approvals.findById(approval.id()).orElseThrow().pending()).isTrue();
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);

    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), 999L, "req_404"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.NOT_FOUND));
  }

  @Test
  void accountDisabledOrChangedToAdminBeforeConfirmBlocksWrite() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    ToolApproval approval = h.approvals.findByToolCallId(
        h.toolCalls.findByRunId(created.runId()).get(0).id()).orElseThrow();

    h.core.setStatus(AgentTestHarness.USER_MAIN, CurrentUser.AccountStatus.DISABLED);
    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "req_disabled"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.approvals.findById(approval.id()).orElseThrow().pending()).isTrue();

    h.core.setStatus(AgentTestHarness.USER_MAIN, CurrentUser.AccountStatus.ACTIVE);
    h.core.setRole(AgentTestHarness.USER_MAIN, CurrentUser.Role.ADMIN);
    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "req_admin"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.approvals.findById(approval.id()).orElseThrow().pending()).isTrue();

    // Restoring business access still allows a legitimate one-time confirmation.
    h.core.setRole(AgentTestHarness.USER_MAIN, CurrentUser.Role.OPS);
    h.llm.enqueueText("恢复后可执行。");
    AgentViews.ApprovalResult result = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_restored");
    assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(h.workbench.questionCreates).hasSize(1);
  }

  @Test
  void validationFailureAtExecutionMarksToolFailedWithNoPartialData() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();

    // Revoke after decision, before the executor revalidates.
    h.approvals.decideIfPending(approval.id(), ApprovalDecision.APPROVED,
        OffsetDateTime.now(h.clock), "", call.arguments());
    h.toolCalls.updateIfStatus(call.withStatus(ToolCallStatus.APPROVED, OffsetDateTime.now(h.clock),
        "", null, null), ToolCallStatus.PENDING_APPROVAL);
    h.core.messages.remove(803L);
    h.llm.enqueueText("工具执行失败，未创建问题单。");

    AgentViews.ApprovalResult result = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_fail_exec");

    assertThat(result.decision()).isEqualTo(ApprovalDecision.APPROVED);
    assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
    assertThat(result.message()).contains("来源消息");
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.FAILED);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.FAILED);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED).get(0).entry().result())
        .isEqualTo(com.astra.core.api.AuditService.Result.FAILED);
    assertAllTraceSchemas(h, created.runId());
    // Same-direction replay after a failed execution returns existing FAILED result, no retry.
    AgentViews.ApprovalResult replay = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_replay_fail");
    assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).hasSize(1);
  }

  @Test
  void pendingApprovalForTerminalRunIsClosedWithoutExecution() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();

    // Simulate an externally terminal run (e.g. crashed/closed worker) while approval is pending.
    var run = h.run(created.runId());
    h.runs.updateIfStatus(run.withStatus(AgentRunStatus.FAILED, h.clock.instant()
        .atZone(h.clock.getZone()).toOffsetDateTime(), "INTERNAL_ERROR", "中断"),
        AgentRunStatus.WAITING_APPROVAL);

    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "req_orphan"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    assertThat(h.approvals.findById(approval.id()).orElseThrow().decision())
        .isEqualTo(ApprovalDecision.REJECTED);
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.CANCELLED);
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.approvals.findPendingExpired(h.clock.instant()
        .atZone(h.clock.getZone()).toOffsetDateTime().plusYears(1))).isEmpty();
  }

  @Test
  void interruptedApprovalDecisionRecoversOnSameDirectionRetryAndOppositeConflicts() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    // Simulate a crash after the approval decision persisted but before tool/audit/execution.
    h.approvals.decideIfPending(approval.id(), ApprovalDecision.APPROVED,
        OffsetDateTime.now(h.clock), "", call.arguments());

    assertThatThrownBy(() -> h.approvalService.reject(h.core.requireCurrent(), approval.id(),
        "反悔", "req_opposite"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.PENDING_APPROVAL);

    h.llm.enqueueText("恢复执行成功");
    AgentViews.ApprovalResult recovered = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_recover");
    assertThat(recovered.decision()).isEqualTo(ApprovalDecision.APPROVED);
    assertThat(recovered.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(h.workbench.questionCreates).hasSize(1);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).hasSize(1);
    assertThat(h.traceTypes(created.runId())).containsSubsequence(
        "approval_decided", "tool_result", "run_finished");
    assertAllTraceSchemas(h, created.runId());

    AgentViews.ApprovalResult replay = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_recover_again");
    assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(h.workbench.questionCreates).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).hasSize(1);
  }

  @Test
  void crashAfterDecisionAndToolStatusPersistedRecoversExecutionOnce() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    OffsetDateTime now = OffsetDateTime.now(h.clock);
    h.approvals.decideIfPending(approval.id(), ApprovalDecision.APPROVED, now, "", call.arguments());
    h.toolCalls.updateIfStatus(call.withStatus(ToolCallStatus.APPROVED, now, "", null, null),
        ToolCallStatus.PENDING_APPROVAL);

    assertThatThrownBy(() -> h.approvalService.reject(h.core.requireCurrent(), approval.id(),
        null, "req_opposite"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.approvals.findById(approval.id()).orElseThrow().decision())
        .isEqualTo(ApprovalDecision.APPROVED);
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.APPROVED);

    h.llm.enqueueText("中断后恢复完成");
    AgentViews.ApprovalResult recovered = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_recover_approved");
    assertThat(recovered.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(h.workbench.questionCreates).hasSize(1);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertAllTraceSchemas(h, created.runId());
  }

  @Test
  void approvalAuditFailureRollsBackDecisionAndToolStatusThenRetryExecutesOnce() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    h.core.failAuditAction = AuditAction.AGENT_TOOL_APPROVED;
    h.core.failAuditRemaining = 1;

    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "req_audit_fail"))
        .isInstanceOf(IllegalStateException.class);
    assertThat(h.approvals.findById(approval.id()).orElseThrow().pending()).isTrue();
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.PENDING_APPROVAL);
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);
    assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED)).isEmpty();
    assertThat(h.traceTypes(created.runId())).containsExactly(
        "run_started", "status", "tool_call", "approval_required");

    h.llm.enqueueText("重试成功");
    AgentViews.ApprovalResult retried = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_audit_retry");
    assertThat(retried.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(h.workbench.questionCreates).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).hasSize(1);
    assertAllTraceSchemas(h, created.runId());
  }

  @Test
  void rejectAuditFailureRollsBackAndInterruptedRejectRecovers() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startTaskApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    h.core.failAuditAction = AuditAction.AGENT_TOOL_REJECTED;
    h.core.failAuditRemaining = 1;

    assertThatThrownBy(() -> h.approvalService.reject(h.core.requireCurrent(), approval.id(),
        "不要了", "req_reject_audit_fail"))
        .isInstanceOf(IllegalStateException.class);
    assertThat(h.approvals.findById(approval.id()).orElseThrow().pending()).isTrue();
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.PENDING_APPROVAL);
    assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).isEmpty();
    assertThat(h.traceTypes(created.runId())).doesNotContain("approval_decided");

    // Simulate a legacy partial rejection: decision persisted, tool row still pending.
    OffsetDateTime now = OffsetDateTime.now(h.clock);
    h.approvals.decideIfPending(approval.id(), ApprovalDecision.REJECTED, now, "不需要");
    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "req_confirm_after_reject"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    h.llm.enqueueText("已取消创建");
    AgentViews.ApprovalResult recovered = h.approvalService.reject(h.core.requireCurrent(),
        approval.id(), "重试取消", "req_reject_recover");
    assertThat(recovered.decision()).isEqualTo(ApprovalDecision.REJECTED);
    assertThat(recovered.toolStatus()).isEqualTo(ToolCallStatus.REJECTED);
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.REJECTED);
    assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).isEmpty();
    assertThat(h.workbench.taskCreates).isEmpty();
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertAllTraceSchemas(h, created.runId());

    int traces = h.events(created.runId()).size();
    AgentViews.ApprovalResult replay = h.approvalService.reject(h.core.requireCurrent(),
        approval.id(), null, "req_reject_replay");
    assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.REJECTED);
    assertThat(h.events(created.runId())).hasSize(traces);
    assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).hasSize(1);
  }

  @Test
  void executorRollsBackBusinessWriteWhenSuccessStateUpdateFails() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    int questionsBefore = h.workbench.questions.size();
    int eventQuestionsBefore = h.workbench.events.get(AgentTestHarness.EVENT_ID)
        .questions().size();
    h.toolCalls.failUpdateTo = ToolCallStatus.SUCCEEDED;
    h.toolCalls.failUpdateRemaining = 1;

    h.llm.enqueueText("执行回滚");
    AgentViews.ApprovalResult result = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_success_update_fail");
    assertThat(result.decision()).isEqualTo(ApprovalDecision.APPROVED);
    assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.workbench.questions).hasSize(questionsBefore);
    assertThat(h.workbench.events.get(AgentTestHarness.EVENT_ID).questions())
        .hasSize(eventQuestionsBefore);
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.FAILED);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED).get(0).entry().result())
        .isEqualTo(AuditService.Result.FAILED);
    assertAllTraceSchemas(h, created.runId());
  }

  @Test
  void executorRollsBackPartialWorkbenchWriteOnWorkbenchFailure() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    int questionsBefore = h.workbench.questions.size();
    int eventQuestionsBefore = h.workbench.events.get(AgentTestHarness.EVENT_ID)
        .questions().size();
    h.workbench.failAfterQuestionCreate = 1;

    h.llm.enqueueText("工作台失败");
    AgentViews.ApprovalResult result = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_workbench_fail");
    assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.workbench.questions).hasSize(questionsBefore);
    assertThat(h.workbench.events.get(AgentTestHarness.EVENT_ID).questions())
        .hasSize(eventQuestionsBefore);
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.FAILED);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED).get(0).entry().result())
        .isEqualTo(AuditService.Result.FAILED);
    assertAllTraceSchemas(h, created.runId());
  }

  @Test
  void executorRollsBackBusinessWriteWhenExecutionAuditFails() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    int questionsBefore = h.workbench.questions.size();
    h.core.failAuditAction = AuditAction.AGENT_TOOL_EXECUTED;
    h.core.failAuditRemaining = 1;

    h.llm.enqueueText("审计失败回滚");
    AgentViews.ApprovalResult result = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_exec_audit_fail");
    assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.workbench.questions).hasSize(questionsBefore);
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.FAILED);
    assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED).get(0).entry().result())
        .isEqualTo(AuditService.Result.FAILED);
    assertAllTraceSchemas(h, created.runId());
  }

  @Test
  void conditionalUpdateFailuresRollBackAndReReadWithoutContradictoryEvents() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();

    h.approvals.failDecideRemaining = 1;
    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "req_decide_race"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.CONFLICT));
    assertThat(h.approvals.findById(approval.id()).orElseThrow().pending()).isTrue();
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.PENDING_APPROVAL);
    assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED)).isEmpty();
    assertThat(h.traceTypes(created.runId())).containsExactly(
        "run_started", "status", "tool_call", "approval_required");

    h.toolCalls.failUpdateTo = ToolCallStatus.CANCELLED;
    h.toolCalls.failUpdateRemaining = 1;
    assertThatThrownBy(() -> h.chatService.cancelRun(h.core.requireCurrent(),
        created.runId(), "req_cancel_race"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.CONFLICT));
    assertThat(h.approvals.findById(approval.id()).orElseThrow().pending()).isTrue();
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.PENDING_APPROVAL);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);
    assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).isEmpty();
    assertThat(h.audits(AuditAction.AGENT_RUN_CANCELLED)).isEmpty();
    assertThat(h.traceTypes(created.runId())).containsExactly(
        "run_started", "status", "tool_call", "approval_required");

    AgentViews.RunSummary cancelled = h.chatService.cancelRun(h.core.requireCurrent(),
        created.runId(), "req_cancel_retry");
    assertThat(cancelled.status()).isEqualTo(AgentRunStatus.CANCELLED);
    assertThat(h.approvals.findById(approval.id()).orElseThrow().decision())
        .isEqualTo(ApprovalDecision.REJECTED);
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.CANCELLED);
    assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_RUN_CANCELLED)).hasSize(1);
    assertThat(h.workbench.questionCreates).isEmpty();
    assertAllTraceSchemas(h, created.runId());
  }

  @Test
  void cancelAuditFailureRollsBackRunApprovalToolAndTrace() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    h.core.failAuditAction = AuditAction.AGENT_TOOL_REJECTED;
    h.core.failAuditRemaining = 1;

    assertThatThrownBy(() -> h.chatService.cancelRun(h.core.requireCurrent(),
        created.runId(), "req_cancel_audit_fail"))
        .isInstanceOf(IllegalStateException.class);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);
    assertThat(h.approvals.findById(approval.id()).orElseThrow().pending()).isTrue();
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.PENDING_APPROVAL);
    assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).isEmpty();
    assertThat(h.audits(AuditAction.AGENT_RUN_CANCELLED)).isEmpty();
    assertThat(h.traceTypes(created.runId())).containsExactly(
        "run_started", "status", "tool_call", "approval_required");

    AgentViews.RunSummary cancelled = h.chatService.cancelRun(h.core.requireCurrent(),
        created.runId(), "req_cancel_audit_retry");
    assertThat(cancelled.status()).isEqualTo(AgentRunStatus.CANCELLED);
    assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_RUN_CANCELLED)).hasSize(1);
    assertAllTraceSchemas(h, created.runId());
  }

  @Test
  void revokedOwnerCannotExecuteRecoveredApprovalThenRestoredOwnerExecutesOnce() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    OffsetDateTime now = OffsetDateTime.now(h.clock);
    h.approvals.decideIfPending(approval.id(), ApprovalDecision.APPROVED, now, "", call.arguments());
    h.toolCalls.updateIfStatus(call.withStatus(ToolCallStatus.APPROVED, now, "", null, null),
        ToolCallStatus.PENDING_APPROVAL);

    h.core.setRole(AgentTestHarness.USER_MAIN, CurrentUser.Role.ADMIN);
    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "req_revoked"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).isEmpty();

    h.core.setRole(AgentTestHarness.USER_MAIN, CurrentUser.Role.OPS);
    h.core.setStatus(AgentTestHarness.USER_MAIN, CurrentUser.AccountStatus.DISABLED);
    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "req_disabled"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThat(h.workbench.questionCreates).isEmpty();

    h.core.setStatus(AgentTestHarness.USER_MAIN, CurrentUser.AccountStatus.ACTIVE);
    h.llm.enqueueText("恢复权限执行");
    AgentViews.ApprovalResult result = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_restored_exec");
    assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(h.workbench.questionCreates).hasSize(1);
    assertAllTraceSchemas(h, created.runId());
  }

  @Test
  void nonOwnerAdminAndDisabledRejectAndCancelAreForbiddenWithStateIntact() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    CurrentUser outsider = h.core.users.get(AgentTestHarness.USER_OUTSIDER);

    assertThatThrownBy(() -> h.approvalService.reject(outsider, approval.id(), null, "r1"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.approvalService.reject(h.admin(), approval.id(), null, "r2"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.chatService.cancelRun(outsider, created.runId(), "r3"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.chatService.cancelRun(h.admin(), created.runId(), "r4"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));

    h.core.setStatus(AgentTestHarness.USER_MAIN, CurrentUser.AccountStatus.DISABLED);
    assertThatThrownBy(() -> h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
        "r5"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.approvalService.reject(h.core.requireCurrent(), approval.id(),
        null, "r6"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    h.core.setStatus(AgentTestHarness.USER_MAIN, CurrentUser.AccountStatus.ACTIVE);

    assertThat(h.approvals.findById(approval.id()).orElseThrow().pending()).isTrue();
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.PENDING_APPROVAL);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).isEmpty();
    assertThat(h.audits(AuditAction.AGENT_RUN_CANCELLED)).isEmpty();
  }

  @Test
  void confirmAndCancelConcurrentRequestsLeaveOneCoherentOutcome() throws Exception {
    for (int i = 0; i < 8; i++) {
      AgentTestHarness h = new AgentTestHarness();
      AgentViews.Session session = h.newSession();
      AgentViews.RunCreated created = startQuestionApproval(h, session);
      var call = h.toolCalls.findByRunId(created.runId()).get(0);
      ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
      h.llm.enqueueText("并发确认完成");
      CurrentUser owner = h.core.requireCurrent();
      Outcome[] outcomes = runTogether(
          () -> h.approvalService.confirm(owner, approval.id(), "req_confirm_race"),
          () -> h.chatService.cancelRun(owner, created.runId(), "req_cancel_race"));
      assertAllTraceSchemas(h, created.runId());
      if (!h.workbench.questionCreates.isEmpty()) {
        assertThat(h.workbench.questionCreates).hasSize(1);
        assertThat(outcomes[0].error()).isNull();
        assertThat(outcomes[1].error()).isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.CONFLICT));
        assertThat(h.approvals.findById(approval.id()).orElseThrow().decision())
            .isEqualTo(ApprovalDecision.APPROVED);
        assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
            .isEqualTo(ToolCallStatus.SUCCEEDED);
        assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
        assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).isEmpty();
        assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED)).hasSize(1);
        assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).hasSize(1);
        assertThat(h.audits(AuditAction.AGENT_RUN_CANCELLED)).isEmpty();
        assertThat(h.events(created.runId()).stream()
            .filter(e -> e.type().wireName().equals("run_finished"))
            .noneMatch(e -> "CANCELLED".equals(e.payload().get("status")))).isTrue();
      } else {
        assertThat(outcomes[0].error()).isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
        assertThat(outcomes[1].error()).isNull();
        assertThat(h.approvals.findById(approval.id()).orElseThrow().decision())
            .isEqualTo(ApprovalDecision.REJECTED);
        assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
            .isEqualTo(ToolCallStatus.CANCELLED);
        assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.CANCELLED);
        assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED)).isEmpty();
        assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).isEmpty();
        assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).hasSize(1);
        assertThat(h.audits(AuditAction.AGENT_RUN_CANCELLED)).hasSize(1);
        long decided = h.events(created.runId()).stream()
            .filter(e -> e.type().wireName().equals("approval_decided")).count();
        long results = h.events(created.runId()).stream()
            .filter(e -> e.type().wireName().equals("tool_result")).count();
        assertThat(decided).isEqualTo(1);
        assertThat(results).isEqualTo(1);
      }
    }
  }

  @Test
  void confirmAndScheduledExpiryConcurrentRequestsLeaveOneCoherentOutcome() throws Exception {
    for (int i = 0; i < 8; i++) {
      AgentTestHarness h = new AgentTestHarness();
      AgentViews.Session session = h.newSession();
      AgentViews.RunCreated created = startQuestionApproval(h, session);
      var call = h.toolCalls.findByRunId(created.runId()).get(0);
      ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
      h.clock.advanceMinutes(10);
      h.llm.enqueueText("过期后继续");
      CurrentUser owner = h.core.requireCurrent();
      Outcome[] outcomes = runTogether(
          () -> h.approvalService.confirm(owner, approval.id(), "req_confirm_expiry"),
          () -> h.approvalService.expirePending());
      assertAllTraceSchemas(h, created.runId());
      assertThat(outcomes[0].error()).isInstanceOfSatisfying(BusinessException.class,
          ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
      assertThat(outcomes[1].error()).isNull();
      assertThat(h.workbench.questionCreates).isEmpty();
      assertThat(h.approvals.findById(approval.id()).orElseThrow().decision())
          .isEqualTo(ApprovalDecision.REJECTED);
      assertThat(h.approvals.findById(approval.id()).orElseThrow().note()).contains("过期");
      assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
          .isEqualTo(ToolCallStatus.CANCELLED);
      assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
      assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).hasSize(1);
      assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).isEmpty();
      long decided = h.events(created.runId()).stream()
          .filter(e -> e.type().wireName().equals("approval_decided")).count();
      long results = h.events(created.runId()).stream()
          .filter(e -> e.type().wireName().equals("tool_result")).count();
      assertThat(decided).isEqualTo(1);
      assertThat(results).isEqualTo(1);
    }
  }

  @Test
  void cancelAndScheduledExpiryConcurrentRequestsLeaveOneCoherentOutcome() throws Exception {
    for (int i = 0; i < 8; i++) {
      AgentTestHarness h = new AgentTestHarness();
      AgentViews.Session session = h.newSession();
      AgentViews.RunCreated created = startQuestionApproval(h, session);
      var call = h.toolCalls.findByRunId(created.runId()).get(0);
      ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
      h.clock.advanceMinutes(10);
      CurrentUser owner = h.core.requireCurrent();
      Outcome[] outcomes = runTogether(
          () -> h.chatService.cancelRun(owner, created.runId(), "req_cancel_expiry"),
          () -> h.approvalService.expirePending());
      assertAllTraceSchemas(h, created.runId());
      assertThat(h.workbench.questionCreates).isEmpty();
      assertThat(h.approvals.findById(approval.id()).orElseThrow().decision())
          .isEqualTo(ApprovalDecision.REJECTED);
      assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
          .isEqualTo(ToolCallStatus.CANCELLED);
      assertThat(h.audits(AuditAction.AGENT_TOOL_REJECTED)).hasSize(1);
      assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).isEmpty();
      long decided = h.events(created.runId()).stream()
          .filter(e -> e.type().wireName().equals("approval_decided")).count();
      long results = h.events(created.runId()).stream()
          .filter(e -> e.type().wireName().equals("tool_result")).count();
      assertThat(decided).isEqualTo(1);
      assertThat(results).isEqualTo(1);
      if (h.run(created.runId()).status() == AgentRunStatus.CANCELLED) {
        assertThat(outcomes[0].error()).isNull();
        assertThat(h.audits(AuditAction.AGENT_RUN_CANCELLED)).hasSize(1);
        assertThat(h.traceTypes(created.runId())).contains("run_finished");
      } else {
        assertThat(outcomes[0].error()).isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.CONFLICT));
        assertThat(h.audits(AuditAction.AGENT_RUN_CANCELLED)).isEmpty();
      }
    }
  }

  @Test
  void immediateConfirmInApprovalRequiredEventContinuesRunToTerminalState() {
    ControlledExecutor executor = new ControlledExecutor();
    AgentTestHarness h = new AgentTestHarness(executor);
    AgentViews.Session session = h.newSession();
    h.llm.enqueueToolCall("cq-fast", "create_question",
        "{\"eventId\":2,\"title\":\"即时确认\",\"questionText\":\"是否立即执行？\","
            + "\"assigneeId\":8,\"sourceMessageIds\":[803]}");
    h.llm.enqueueText("问题单已创建完成。");
    AgentViews.RunCreated created = h.startWithEvidence(session.id(), "收到审批事件后立即确认");
    long runId = created.runId();

    AtomicInteger approvalEvents = new AtomicInteger();
    AtomicReference<Throwable> listenerError = new AtomicReference<>();
    AtomicReference<AgentRunStatus> runStatusAtPublish = new AtomicReference<>();
    AtomicReference<ToolCallStatus> toolStatusAtPublish = new AtomicReference<>();
    AtomicReference<ApprovalDecision> decisionAtPublish = new AtomicReference<>();
    h.eventBus.subscribe(runId, event -> {
      if (event.type() != AgentTraceType.APPROVAL_REQUIRED
          || approvalEvents.getAndIncrement() > 0) {
        return;
      }
      try {
        runStatusAtPublish.set(h.run(runId).status());
        var call = h.toolCalls.findByRunId(runId).get(0);
        toolStatusAtPublish.set(call.status());
        ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
        decisionAtPublish.set(approval.decision());
        h.approvalService.confirm(h.core.requireCurrent(), approval.id(),
            "req_immediate_confirm");
      } catch (Throwable error) {
        listenerError.set(error);
      }
    });

    // The controlled worker pauses and publishes approval_required; the listener confirms inside
    // the event callback without any sleep or polling. The resumed step stays queued.
    executor.runNext();

    assertThat(listenerError.get()).isNull();
    assertThat(approvalEvents.get()).isEqualTo(1);
    assertThat(runStatusAtPublish.get()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);
    assertThat(toolStatusAtPublish.get()).isEqualTo(ToolCallStatus.PENDING_APPROVAL);
    assertThat(decisionAtPublish.get()).isNull();
    assertThat(h.workbench.questionCreates).hasSize(1);
    assertThat(h.toolCalls.findByRunId(runId).get(0).status())
        .isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(executor.size()).isEqualTo(1);

    executor.runAll();

    assertThat(h.run(runId).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.workbench.questionCreates).hasSize(1);
    assertThat(h.traceTypes(runId)).containsExactly(
        "run_started", "status", "tool_call", "approval_required", "approval_decided",
        "tool_result", "text_delta", "text", "run_finished");
    List<AgentTraceEvent> results = h.events(runId).stream()
        .filter(e -> e.type() == AgentTraceType.TOOL_RESULT).toList();
    assertThat(results).hasSize(1);
    assertThat(results.get(0).payload().get("status")).isEqualTo("SUCCEEDED");
    assertAllTraceSchemas(h, runId);
  }

  @Test
  void consecutiveAuditFailuresRollBackThenRetryPublishesTerminalToolResult() {
    AgentTestHarness h = new AgentTestHarness();
    AgentViews.Session session = h.newSession();
    AgentViews.RunCreated created = startQuestionApproval(h, session);
    var call = h.toolCalls.findByRunId(created.runId()).get(0);
    ToolApproval approval = h.approvals.findByToolCallId(call.id()).orElseThrow();
    int questionsBefore = h.workbench.questions.size();
    int eventQuestionsBefore = h.workbench.events.get(AgentTestHarness.EVENT_ID)
        .questions().size();

    // Execution success audit fails, then the follow-up markFailed audit also fails.
    h.core.failAuditAction = AuditAction.AGENT_TOOL_EXECUTED;
    h.core.failAuditRemaining = 2;
    AgentViews.ApprovalResult first = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_double_audit_fail");

    assertThat(first.decision()).isEqualTo(ApprovalDecision.APPROVED);
    assertThat(first.toolStatus()).isEqualTo(ToolCallStatus.APPROVED);
    assertThat(h.workbench.questionCreates).isEmpty();
    assertThat(h.workbench.questions).hasSize(questionsBefore);
    assertThat(h.workbench.events.get(AgentTestHarness.EVENT_ID).questions())
        .hasSize(eventQuestionsBefore);
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.APPROVED);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).isEmpty();
    assertThat(h.events(created.runId())).noneMatch(e ->
        e.type() == AgentTraceType.TOOL_RESULT);

    h.llm.enqueueText("重试后执行成功。");
    AgentViews.ApprovalResult retried = h.approvalService.confirm(h.core.requireCurrent(),
        approval.id(), "req_double_audit_retry");

    assertThat(retried.decision()).isEqualTo(ApprovalDecision.APPROVED);
    assertThat(retried.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(h.workbench.questionCreates).hasSize(1);
    assertThat(h.workbench.questions).hasSize(questionsBefore + 1);
    assertThat(h.workbench.events.get(AgentTestHarness.EVENT_ID).questions())
        .hasSize(eventQuestionsBefore + 1);
    assertThat(h.toolCalls.findById(call.id()).orElseThrow().status())
        .isEqualTo(ToolCallStatus.SUCCEEDED);
    assertThat(h.run(created.runId()).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.audits(AuditAction.AGENT_TOOL_APPROVED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED)).hasSize(1);
    assertThat(h.audits(AuditAction.AGENT_TOOL_EXECUTED).get(0).entry().result())
        .isEqualTo(AuditService.Result.SUCCESS);
    List<AgentTraceEvent> results = h.events(created.runId()).stream()
        .filter(e -> e.type() == AgentTraceType.TOOL_RESULT).toList();
    assertThat(results).hasSize(1);
    assertThat(results.get(0).payload().get("status")).isEqualTo("SUCCEEDED");
    assertThat(results.get(0).payload().get("toolCallId")).isEqualTo(call.id());
    assertAllTraceSchemas(h, created.runId());
  }

  private static final class ControlledExecutor implements Executor {
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();

    @Override
    public void execute(Runnable command) {
      queue.add(command);
    }

    int size() {
      return queue.size();
    }

    void runNext() {
      Runnable task = queue.poll();
      assertThat(task).isNotNull();
      task.run();
    }

    void runAll() {
      while (!queue.isEmpty()) {
        queue.poll().run();
      }
    }
  }

  private record Outcome(Object value, Throwable error) {}

  private static Outcome[] runTogether(Callable<Object> first, Callable<Object> second)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);
    try {
      Future<Outcome> f1 = pool.submit(() -> {
        start.await();
        return capture(first);
      });
      Future<Outcome> f2 = pool.submit(() -> {
        start.await();
        return capture(second);
      });
      start.countDown();
      return new Outcome[] {f1.get(10, TimeUnit.SECONDS), f2.get(10, TimeUnit.SECONDS)};
    } finally {
      pool.shutdownNow();
    }
  }

  private static Outcome capture(Callable<Object> action) {
    try {
      return new Outcome(action.call(), null);
    } catch (Throwable error) {
      return new Outcome(null, error);
    }
  }
}
