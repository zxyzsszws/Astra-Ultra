package com.astra.agent.approval;

import com.astra.agent.config.AgentProperties;
import com.astra.agent.run.AgentTraceEvent;
import com.astra.agent.run.AgentTraceService;
import com.astra.agent.run.AgentTraceType;
import com.astra.agent.run.ToolCall;
import com.astra.agent.run.ToolCallRepository;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.runtime.RunResumeTrigger;
import com.astra.agent.session.AgentRun;
import com.astra.agent.session.AgentRunRepository;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.support.AgentAccess;
import com.astra.agent.support.AgentLocks;
import com.astra.agent.support.AgentTransactions;
import com.astra.agent.tool.ToolName;
import com.astra.agent.tool.ToolReference;
import com.astra.agent.tool.WriteArguments;
import com.astra.agent.view.AgentViews;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.CurrentUserProvider;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Write-tool approval state machine: idempotent same-direction, TTL expiry, owner-only. */
@Service
public class AgentApprovalService {
  private static final String NOTE_EXPIRED = "审批已过期";
  private static final String NOTE_RUN_CANCELLED = "运行已取消";

  private final ToolApprovalRepository approvals;
  private final ToolCallRepository toolCalls;
  private final AgentRunRepository runs;
  private final AgentTraceService traces;
  private final AuditService audit;
  private final ApprovedToolExecutor executor;
  private final CurrentUserProvider currentUsers;
  private final RunResumeTrigger resumeTrigger;
  private final AgentLocks locks;
  private final AgentTransactions transactions;
  private final Clock clock;

  public AgentApprovalService(ToolApprovalRepository approvals, ToolCallRepository toolCalls,
                              AgentRunRepository runs, AgentTraceService traces,
                              AuditService audit, ApprovedToolExecutor executor,
                              CurrentUserProvider currentUsers, RunResumeTrigger resumeTrigger,
                              AgentLocks locks, AgentTransactions transactions,
                              AgentProperties properties, Clock clock) {
    this.approvals = approvals;
    this.toolCalls = toolCalls;
    this.runs = runs;
    this.traces = traces;
    this.audit = audit;
    this.executor = executor;
    this.currentUsers = currentUsers;
    this.resumeTrigger = resumeTrigger;
    this.locks = locks;
    this.transactions = transactions;
    this.clock = clock;
  }

  public AgentViews.ApprovalResult confirm(CurrentUser actor, long approvalId, String requestId) {
    return confirm(actor, approvalId, null, requestId);
  }

  public AgentViews.PendingApproval pending(CurrentUser actor, long approvalId) {
    AgentAccess.requireBusiness(actor);
    long runId = resolveRunId(approvalId);
    return transactions.inTransaction(() -> {
      lockDecision(runId, approvalId);
      Context ctx = loadContext(actor, approvalId);
      if (!ctx.approval().pending() || ctx.run().status() != AgentRunStatus.WAITING_APPROVAL
          || ctx.call().status() != ToolCallStatus.PENDING_APPROVAL
          || !OffsetDateTime.now(clock).isBefore(ctx.approval().expiresAt())) throw alreadyDecided();
      var args = executor.validate(ctx.run(), ctx.call(), reloadFreshActor(actor),
          ctx.call().arguments(), true);
      return new AgentViews.PendingApproval(approvalId, ctx.call().id(), ctx.call().toolName(),
          ctx.approval().expiresAt(), args, WriteArguments.missing(ctx.call().toolName(), args));
    });
  }

  private void lockDecision(long runId, long approvalId) {
    runs.lock(runId).orElseThrow(AgentApprovalService::alreadyDecided);
    approvals.lock(approvalId).orElseThrow(AgentApprovalService::alreadyDecided);
  }

  public AgentViews.ApprovalResult confirm(CurrentUser actor, long approvalId,
                                           Map<String, Object> edited, String requestId) {
    AgentAccess.requireBusiness(actor);
    long runId = resolveRunId(approvalId);
    return locks.withLock(AgentLocks.runKey(runId),
        () -> confirmLocked(actor, approvalId, edited, requestId));
  }

  public AgentViews.ApprovalResult reject(CurrentUser actor, long approvalId, String note,
                                          String requestId) {
    AgentAccess.requireBusiness(actor);
    long runId = resolveRunId(approvalId);
    return locks.withLock(AgentLocks.runKey(runId),
        () -> rejectLocked(actor, approvalId, note, requestId));
  }

  private AgentViews.ApprovalResult confirmLocked(CurrentUser actor, long approvalId,
                                                  Map<String, Object> edited, String requestId) {
    Context ctx = loadContext(actor, approvalId);
    CurrentUser fresh = reloadFreshActor(actor);
    ToolApproval approval = ctx.approval();
    ToolCall call = ctx.call();
    AgentRun run = ctx.run();
    OffsetDateTime now = OffsetDateTime.now(clock);

    if (approval.decision() == ApprovalDecision.REJECTED || call.status() == ToolCallStatus.CANCELLED
        || run.status() == AgentRunStatus.CANCELLED) {
      throw alreadyDecided();
    }
    if (approval.decision() == null) {
      if (run.status().terminal()) {
        closeOrphanSafely(fresh, approval, call, run, now, requestId);
        throw new BusinessException(ErrorCode.APPROVAL_ALREADY_DECIDED, "审批已失效");
      }
      if (!now.isBefore(approval.expiresAt())) {
        expireForDecision(approval.id(), now, requestId);
        throw alreadyDecided();
      }
      DecisionOutcome decision;
      ToolApproval decisionApproval = approval;
      ToolCall decisionCall = call;
      try {
        decision = transactions.inTransaction(
            () -> approveDecisionTx(fresh, decisionApproval, decisionCall, requestId, edited));
      } catch (StateRaceException ex) {
        decision = DecisionOutcome.RACE;
      }
      if (decision != DecisionOutcome.APPROVED) {
        Context latest = loadContext(actor, approvalId);
        OffsetDateTime latestNow = OffsetDateTime.now(clock);
        if (latest.approval().decision() == null) {
          if (latest.run().status().terminal()) {
            closeOrphanSafely(fresh, latest.approval(), latest.call(), latest.run(),
                latestNow, requestId);
            throw new BusinessException(ErrorCode.APPROVAL_ALREADY_DECIDED, "审批已失效");
          }
          if (!latestNow.isBefore(latest.approval().expiresAt())) {
            expireForDecision(approvalId, latestNow, requestId);
            throw alreadyDecided();
          }
          throw new BusinessException(ErrorCode.CONFLICT, "审批状态已变化，请重试");
        }
        if (latest.approval().decision() == ApprovalDecision.REJECTED) {
          throw alreadyDecided();
        }
        approval = latest.approval();
        call = latest.call();
        run = latest.run();
      } else {
        approval = approvals.findById(approvalId).orElseThrow(
            () -> new BusinessException(ErrorCode.NOT_FOUND, "审批不存在"));
        call = toolCalls.findById(call.id()).orElseThrow(
            () -> new BusinessException(ErrorCode.NOT_FOUND, "工具调用不存在"));
        run = runs.findById(run.id()).orElseThrow(
            () -> new BusinessException(ErrorCode.NOT_FOUND, "运行不存在"));
      }
    }

    if (approval.approvedArguments() == null) throw alreadyDecided();
    var requested = executor.validate(run, call, null, edited == null ? call.arguments() : edited, false);
    if (!WriteArguments.normalize(approval.approvedArguments()).equals(requested)) {
      throw new BusinessException(ErrorCode.CONFLICT, "确认参数与已批准版本不一致");
    }

    // Recovery for a decision committed before the tool row/execution was completed.
    if (call.status() == ToolCallStatus.PENDING_APPROVAL) {
      ToolCall pendingCall = call;
      try {
        transactions.inTransaction(() -> {
          ToolApproval currentApproval = approvals.findById(approvalId).orElse(null);
          ToolCall currentCall = toolCalls.findById(pendingCall.id()).orElse(null);
          if (currentApproval == null || currentCall == null) {
            throw new StateRaceException();
          }
          if (currentApproval.decision() != ApprovalDecision.APPROVED) {
            throw new StateRaceException();
          }
          if (currentCall.status() == ToolCallStatus.PENDING_APPROVAL) {
            ToolCall approved = currentCall.withStatus(ToolCallStatus.APPROVED, now, "", null, null);
            if (!toolCalls.updateIfStatus(approved, ToolCallStatus.PENDING_APPROVAL)) {
              throw new StateRaceException();
            }
            audit.append(fresh, new AuditService.Entry(AuditAction.AGENT_TOOL_APPROVED,
                AuditTarget.AGENT_TOOL_CALL, currentCall.id(), currentCall.toolName().wireName(),
                "确认执行写入工具 " + currentCall.toolName().wireName(),
                AuditService.Result.SUCCESS, requestId));
          } else if (currentCall.status() != ToolCallStatus.APPROVED) {
            throw new StateRaceException();
          }
          return null;
        });
      } catch (StateRaceException ex) {
        Context latest = loadContext(actor, approvalId);
        if (latest.approval().decision() == null
            || latest.approval().decision() == ApprovalDecision.REJECTED) {
          throw alreadyDecided();
        }
        approval = latest.approval();
        call = latest.call();
        run = latest.run();
        if (call.status() == ToolCallStatus.PENDING_APPROVAL) {
          throw new BusinessException(ErrorCode.CONFLICT, "审批状态已变化，请重试");
        }
      }
      call = toolCalls.findById(call.id()).orElse(call);
    }

    if (call.status() != ToolCallStatus.APPROVED) {
      ToolApproval latestApproval = approvals.findById(approvalId).orElse(approval);
      ToolCall latestCall = toolCalls.findById(call.id()).orElse(call);
      AgentRun latestRun = runs.findById(run.id()).orElse(run);
      ensureApprovalArtifacts(latestRun.id(), approvalId, ApprovalDecision.APPROVED,
          latestCall, outcomeFor(latestCall));
      resumeIfWaitingSettled(latestRun.id(), latestCall, requestId);
      return result(latestApproval, latestCall, "审批已处理");
    }

    ToolExecutionOutcome outcome = executeSafely(call.id(), approvalId, requestId);
    ToolApproval after = approvals.findById(approvalId)
        .orElse(new ToolApproval(approval.id(), approval.toolCallId(), approval.userId(),
            ApprovalDecision.APPROVED, now, approval.expiresAt(), "", approval.createdAt()));
    ToolCall callAfter = toolCalls.findById(call.id()).orElse(call);
    AgentRun runAfter = runs.findById(run.id()).orElse(run);
    ensureApprovalArtifacts(runAfter.id(), approvalId, ApprovalDecision.APPROVED, callAfter,
        outcome);
    resumeIfWaitingSettled(runAfter.id(), callAfter, requestId);
    String message = outcome.message() != null && !outcome.message().isBlank()
        ? outcome.message()
        : callAfter.status() == ToolCallStatus.SUCCEEDED ? "执行成功"
            : callAfter.resultSummary();
    return new AgentViews.ApprovalResult(after.id(), call.id(), ApprovalDecision.APPROVED,
        callAfter.status(), after.decidedAt(), after.expiresAt(), message);
  }

  private DecisionOutcome approveDecisionTx(CurrentUser fresh, ToolApproval approval,
                                            ToolCall call, String requestId,
                                            Map<String, Object> edited) {
    lockDecision(call.runId(), approval.id());
    var ctx = loadContext(fresh, approval.id());
    if (!ctx.approval().pending() || ctx.run().status() != AgentRunStatus.WAITING_APPROVAL
        || ctx.call().status() != ToolCallStatus.PENDING_APPROVAL) return DecisionOutcome.RACE;
    var approved = executor.validate(ctx.run(), ctx.call(), reloadFreshActor(fresh),
        edited == null ? ctx.call().arguments() : edited, false);
    OffsetDateTime now = OffsetDateTime.now(clock);
    if (!now.isBefore(ctx.approval().expiresAt())
        || !approvals.decideIfPending(approval.id(), ApprovalDecision.APPROVED, now, "", approved)) {
      return DecisionOutcome.RACE;
    }
    ToolCall current = toolCalls.findById(call.id()).orElse(null);
    if (current == null || current.status() != ToolCallStatus.PENDING_APPROVAL) {
      throw new StateRaceException();
    }
    ToolCall approvedCall = current.withStatus(ToolCallStatus.APPROVED, now, "", null, null);
    if (!toolCalls.updateIfStatus(approvedCall, ToolCallStatus.PENDING_APPROVAL)) {
      throw new StateRaceException();
    }
    audit.append(fresh, new AuditService.Entry(AuditAction.AGENT_TOOL_APPROVED,
        AuditTarget.AGENT_TOOL_CALL, call.id(), call.toolName().wireName(),
        "确认 " + call.toolName().wireName() + " 修改字段 "
            + WriteArguments.changed(call.arguments(), approved), AuditService.Result.SUCCESS,
        requestId));
    return DecisionOutcome.APPROVED;
  }

  private AgentViews.ApprovalResult rejectLocked(CurrentUser actor, long approvalId, String note,
                                                 String requestId) {
    Context ctx = loadContext(actor, approvalId);
    CurrentUser fresh = reloadFreshActor(actor);
    ToolApproval approval = ctx.approval();
    ToolCall call = ctx.call();
    AgentRun run = ctx.run();
    OffsetDateTime now = OffsetDateTime.now(clock);

    if (approval.decision() != null) {
      if (approval.decision() == ApprovalDecision.REJECTED
          && call.status() == ToolCallStatus.REJECTED) {
        ensureApprovalArtifacts(run.id(), approvalId, ApprovalDecision.REJECTED, call,
            outcomeFor(call));
        resumeIfWaiting(run.id(), requestId);
        return result(approval, call, "审批已处理");
      }
      if (approval.decision() == ApprovalDecision.REJECTED
          && call.status() == ToolCallStatus.PENDING_APPROVAL) {
        // Recover a rejected decision whose tool status update was interrupted.
        try {
          transactions.inTransaction(() -> {
            ToolCall current = toolCalls.findById(call.id()).orElse(null);
            if (current == null || current.status() != ToolCallStatus.PENDING_APPROVAL) {
              throw new StateRaceException();
            }
            String summary = summaryForNote(approval.note());
            ToolCall rejected = current.withStatus(ToolCallStatus.REJECTED, now,
                truncate(summary, 1000), null, null);
            if (!toolCalls.updateIfStatus(rejected, ToolCallStatus.PENDING_APPROVAL)) {
              throw new StateRaceException();
            }
            audit.append(fresh, new AuditService.Entry(AuditAction.AGENT_TOOL_REJECTED,
                AuditTarget.AGENT_TOOL_CALL, current.id(), current.toolName().wireName(),
                "取消写入工具 " + current.toolName().wireName(),
                AuditService.Result.SUCCESS, requestId));
            return null;
          });
          ToolCall repaired = toolCalls.findById(call.id()).orElse(call);
          ensureApprovalArtifacts(run.id(), approvalId, ApprovalDecision.REJECTED, repaired,
              outcomeFor(repaired));
          resumeIfWaiting(run.id(), requestId);
          return result(approval, repaired, "审批已处理");
        } catch (StateRaceException ex) {
          Context latest = loadContext(actor, approvalId);
          if (latest.approval().decision() == ApprovalDecision.REJECTED
              && latest.call().status() == ToolCallStatus.REJECTED) {
            ensureApprovalArtifacts(latest.run().id(), approvalId, ApprovalDecision.REJECTED,
                latest.call(), outcomeFor(latest.call()));
            resumeIfWaiting(latest.run().id(), requestId);
            return result(latest.approval(), latest.call(), "审批已处理");
          }
          throw alreadyDecided();
        }
      }
      throw alreadyDecided();
    }
    if (run.status().terminal()) {
      closeOrphanSafely(fresh, approval, call, run, now, requestId);
      throw new BusinessException(ErrorCode.APPROVAL_ALREADY_DECIDED, "审批已失效");
    }
    if (!now.isBefore(approval.expiresAt())) {
      expireForDecision(approval.id(), now, requestId);
      throw alreadyDecided();
    }
    String cleanNote = note == null ? "" : truncate(note.trim(), 500);
    DecisionOutcome decision;
    try {
      decision = transactions.inTransaction(
          () -> rejectDecisionTx(fresh, approval, call, cleanNote, requestId, now));
    } catch (StateRaceException ex) {
      decision = DecisionOutcome.RACE;
    }
    if (decision != DecisionOutcome.REJECTED) {
      Context latest = loadContext(actor, approvalId);
      if (latest.approval().decision() == ApprovalDecision.REJECTED
          && latest.call().status() == ToolCallStatus.REJECTED) {
        ensureApprovalArtifacts(latest.run().id(), approvalId, ApprovalDecision.REJECTED,
            latest.call(), outcomeFor(latest.call()));
        resumeIfWaiting(latest.run().id(), requestId);
        return result(latest.approval(), latest.call(), "审批已处理");
      }
      if (latest.approval().decision() == null) {
        throw new BusinessException(ErrorCode.CONFLICT, "审批状态已变化，请重试");
      }
      throw alreadyDecided();
    }
    ToolApproval after = approvals.findById(approvalId).orElse(approval);
    ToolCall callAfter = toolCalls.findById(call.id()).orElse(call);
    resumeIfWaiting(run.id(), requestId);
    return new AgentViews.ApprovalResult(after.id(), call.id(), ApprovalDecision.REJECTED,
        callAfter.status(), after.decidedAt(), after.expiresAt(), "已取消执行");
  }

  private DecisionOutcome rejectDecisionTx(CurrentUser fresh, ToolApproval approval,
                                           ToolCall call, String cleanNote, String requestId,
                                           OffsetDateTime now) {
    lockDecision(call.runId(), approval.id());
    if (runs.findById(call.runId()).orElseThrow().status() != AgentRunStatus.WAITING_APPROVAL
        || !OffsetDateTime.now(clock).isBefore(approval.expiresAt())) return DecisionOutcome.RACE;
    if (!approvals.decideIfPending(approval.id(), ApprovalDecision.REJECTED, now, cleanNote)) {
      return DecisionOutcome.RACE;
    }
    ToolCall latestCall = toolCalls.findById(call.id()).orElse(null);
    if (latestCall == null || latestCall.status() != ToolCallStatus.PENDING_APPROVAL) {
      throw new StateRaceException();
    }
    String summary = summaryForNote(cleanNote);
    ToolCall rejected = latestCall.withStatus(ToolCallStatus.REJECTED, now,
        truncate(summary, 1000), null, null);
    if (!toolCalls.updateIfStatus(rejected, ToolCallStatus.PENDING_APPROVAL)) {
      throw new StateRaceException();
    }
    audit.append(fresh, new AuditService.Entry(AuditAction.AGENT_TOOL_REJECTED,
        AuditTarget.AGENT_TOOL_CALL, call.id(), call.toolName().wireName(),
        "取消写入工具 " + call.toolName().wireName(), AuditService.Result.SUCCESS, requestId));
    ensureApprovalArtifacts(call.runId(), approval.id(), ApprovalDecision.REJECTED, rejected,
        outcomeFor(rejected));
    return DecisionOutcome.REJECTED;
  }

  /** Scheduled expiry scan; also called explicitly by tests. Returns the number expired. */
  @Scheduled(fixedDelayString = "${astra.agent.approval-scan-ms:5000}")
  public int expirePending() {
    int count = 0;
    OffsetDateTime now = OffsetDateTime.now(clock);
    for (ToolApproval approval : approvals.findPendingExpired(now)) {
      long runId;
      try {
        runId = resolveRunId(approval.id());
      } catch (BusinessException ex) {
        continue;
      }
      Expired[] result = new Expired[1];
      locks.withLock(AgentLocks.runKey(runId), () -> {
        try {
          result[0] = expireOneLocked(approval.id(), now);
        } catch (StateRaceException ignored) {
          result[0] = null;
        }
      });
      if (result[0] != null) {
        resumeIfWaiting(result[0].runId(), null);
        count++;
      }
    }
    return count;
  }

  private void expireForDecision(long approvalId, OffsetDateTime now, String requestId) {
    Expired expired;
    try {
      expired = expireOneLocked(approvalId, now);
    } catch (StateRaceException ex) {
      // The transaction rolled back; another state transition won the race.
      return;
    }
    if (expired != null) {
      resumeIfWaiting(expired.runId(), requestId);
    }
  }

  private void closeOrphanSafely(CurrentUser fresh, ToolApproval approval, ToolCall call,
                                 AgentRun run, OffsetDateTime now, String requestId) {
    try {
      closeOrphan(fresh, approval, call, run, now, requestId);
    } catch (StateRaceException ex) {
      // Conditional update failed and the transaction rolled back; final state stays coherent.
    }
  }

  private void resumeIfWaitingSettled(long runId, ToolCall call, String requestId) {
    ToolCallStatus status = call.status();
    if (status == ToolCallStatus.SUCCEEDED || status == ToolCallStatus.FAILED
        || status == ToolCallStatus.REJECTED || status == ToolCallStatus.CANCELLED) {
      resumeIfWaiting(runId, requestId);
    }
  }

  private Expired expireOneLocked(long approvalId, OffsetDateTime now) {
    long ownerRunId = resolveRunId(approvalId);
    return transactions.inTransaction(() -> {
      lockDecision(ownerRunId, approvalId);
      ToolApproval approval = approvals.findById(approvalId).orElse(null);
      if (approval == null || !approval.pending() || now.isBefore(approval.expiresAt())) {
        return null;
      }
      ToolCall call = toolCalls.findById(approval.toolCallId()).orElse(null);
      if (call == null) {
        return null;
      }
      AgentRun run = runs.findById(call.runId()).orElse(null);
      if (run == null) {
        return null;
      }
      if (!approvals.decideIfPending(approvalId, ApprovalDecision.REJECTED, now, NOTE_EXPIRED)) {
        return null;
      }
      ToolCall callAfter;
      if (call.status() == ToolCallStatus.PENDING_APPROVAL) {
        ToolCall cancelled = call.withStatus(ToolCallStatus.CANCELLED, now, "审批已过期，未执行",
            null, null);
        if (!toolCalls.updateIfStatus(cancelled, ToolCallStatus.PENDING_APPROVAL)) {
          throw new StateRaceException();
        }
        callAfter = cancelled;
      } else if (call.status() == ToolCallStatus.CANCELLED) {
        callAfter = call;
      } else {
        throw new StateRaceException();
      }
      audit.append(null, new AuditService.Entry(AuditAction.AGENT_TOOL_REJECTED,
          AuditTarget.AGENT_TOOL_CALL, call.id(), call.toolName().wireName(),
          "写入工具审批超时自动取消", AuditService.Result.SUCCESS, null));
      ensureApprovalArtifacts(run.id(), approvalId, ApprovalDecision.REJECTED, callAfter,
          outcomeFor(callAfter));
      return new Expired(run.id());
    });
  }

  private void closeOrphan(CurrentUser fresh, ToolApproval approval, ToolCall call, AgentRun run,
                           OffsetDateTime now, String requestId) {
    transactions.inTransaction(() -> {
      ToolApproval current = approvals.findById(approval.id()).orElse(null);
      ToolCall currentCall = toolCalls.findById(call.id()).orElse(null);
      if (current == null || currentCall == null || !current.pending()) {
        return null;
      }
      if (!approvals.decideIfPending(approval.id(), ApprovalDecision.REJECTED, now,
          NOTE_EXPIRED)) {
        return null;
      }
      ToolCall callAfter = currentCall;
      if (currentCall.status() == ToolCallStatus.PENDING_APPROVAL
          || currentCall.status() == ToolCallStatus.APPROVED) {
        ToolCall cancelled = currentCall.withStatus(ToolCallStatus.CANCELLED, now,
            "审批已过期，未执行", null, null);
        if (!toolCalls.updateIfStatus(cancelled, currentCall.status())) {
          throw new StateRaceException();
        }
        callAfter = cancelled;
      } else if (currentCall.status() != ToolCallStatus.CANCELLED) {
        throw new StateRaceException();
      }
      audit.append(fresh, new AuditService.Entry(AuditAction.AGENT_TOOL_REJECTED,
          AuditTarget.AGENT_TOOL_CALL, call.id(), call.toolName().wireName(),
          "审批已失效，写入工具未执行", AuditService.Result.SUCCESS, requestId));
      ensureApprovalArtifacts(run.id(), approval.id(), ApprovalDecision.REJECTED, callAfter,
          outcomeFor(callAfter));
      return null;
    });
  }

  private ToolExecutionOutcome executeSafely(long callId, long approvalId, String requestId) {
    try {
      return executor.execute(callId, approvalId, requestId);
    } catch (ToolExecutionFailure ex) {
      return markFailedSafely(callId, ex.safeMessage(), requestId);
    } catch (BusinessException ex) {
      return markFailedSafely(callId, ex.getMessage(), requestId);
    } catch (RuntimeException ex) {
      return markFailedSafely(callId, "工具执行失败", requestId);
    }
  }

  private ToolExecutionOutcome markFailedSafely(long callId, String message, String requestId) {
    try {
      return executor.markFailed(callId, message, requestId);
    } catch (RuntimeException ex) {
      ToolCall latest = toolCalls.findById(callId).orElse(null);
      if (latest == null) {
        return new ToolExecutionOutcome(callId, 0, ToolName.ANALYZE_EVENT,
            ToolCallStatus.FAILED, false, message, message, List.of());
      }
      return new ToolExecutionOutcome(latest.id(), latest.runId(), latest.toolName(),
          latest.status(), false, latest.resultSummary(), message, List.of());
    }
  }

  private Context loadContext(CurrentUser actor, long approvalId) {
    ToolApproval approval = approvals.findById(approvalId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "审批不存在"));
    ToolCall call = toolCalls.findById(approval.toolCallId())
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "工具调用不存在"));
    AgentRun run = runs.findById(call.runId())
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "运行不存在"));
    if (approval.userId() != actor.userId() || run.userId() != actor.userId()) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "仅运行所属用户可审批");
    }
    return new Context(approval, call, run);
  }

  private long resolveRunId(long approvalId) {
    ToolApproval approval = approvals.findById(approvalId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "审批不存在"));
    ToolCall call = toolCalls.findById(approval.toolCallId())
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "工具调用不存在"));
    return call.runId();
  }

  private CurrentUser reloadFreshActor(CurrentUser actor) {
    CurrentUser fresh = currentUsers.requireActive(actor.userId());
    if (fresh == null || fresh.userId() != actor.userId()) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "账号状态已变化");
    }
    return AgentAccess.requireBusiness(fresh);
  }

  private void resumeIfWaiting(long runId, String requestId) {
    AgentRun latest = runs.findById(runId).orElse(null);
    if (latest != null && latest.status() == AgentRunStatus.WAITING_APPROVAL
        && toolCalls.findByRunId(runId).stream().allMatch(c -> c.status().terminal())) {
      resumeTrigger.resume(runId, requestId);
    }
  }

  private void ensureApprovalArtifacts(long runId, long approvalId, ApprovalDecision decision,
                                       ToolCall call, ToolExecutionOutcome outcome) {
    List<AgentTraceEvent> existing = traces.list(runId);
    boolean decidedExists = existing.stream().anyMatch(e ->
        e.type() == AgentTraceType.APPROVAL_DECIDED
            && Long.valueOf(approvalId).equals(asLong(e.payload().get("approvalId"))));
    if (!decidedExists) {
      appendApprovalDecided(runId, approvalId, decision, call.status());
    }
    if (call.status().terminal()) {
      boolean resultExists = existing.stream().anyMatch(e ->
          e.type() == AgentTraceType.TOOL_RESULT
              && Long.valueOf(call.id()).equals(asLong(e.payload().get("toolCallId")))
              && isTerminalTraceStatus(e.payload().get("status")));
      if (!resultExists) {
        appendToolResult(runId, call, outcome);
      }
    }
  }

  private static boolean isTerminalTraceStatus(Object status) {
    if (status == null) {
      return false;
    }
    String value = String.valueOf(status);
    return ToolCallStatus.SUCCEEDED.name().equals(value)
        || ToolCallStatus.FAILED.name().equals(value)
        || ToolCallStatus.REJECTED.name().equals(value)
        || ToolCallStatus.CANCELLED.name().equals(value);
  }

  private void appendApprovalDecided(long runId, long approvalId, ApprovalDecision decision,
                                     ToolCallStatus toolStatus) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("approvalId", approvalId);
    payload.put("decision", decision.name());
    payload.put("toolStatus", toolStatus.name());
    traces.append(runId, AgentTraceType.APPROVAL_DECIDED, payload);
  }

  private void appendToolResult(long runId, ToolCall call, ToolExecutionOutcome outcome) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("toolCallId", call.id());
    payload.put("toolName", call.toolName().wireName());
    payload.put("status", call.status().name());
    payload.put("resultSummary", truncate(call.resultSummary(), 1000));
    List<Map<String, Object>> refs = refsToMaps(outcome == null ? null : outcome.refs());
    if (!refs.isEmpty()) {
      payload.put("refs", refs);
    }
    traces.append(runId, AgentTraceType.TOOL_RESULT, payload);
  }

  private static ToolExecutionOutcome outcomeFor(ToolCall call) {
    return new ToolExecutionOutcome(call.id(), call.runId(), call.toolName(), call.status(),
        false, call.resultSummary(),
        call.status() == ToolCallStatus.FAILED ? call.errorMessage() : null, List.of());
  }

  private static String summaryForNote(String note) {
    return "用户取消执行";
  }

  private static List<Map<String, Object>> refsToMaps(List<ToolReference> refs) {
    List<Map<String, Object>> result = new ArrayList<>();
    if (refs == null) {
      return result;
    }
    for (ToolReference ref : refs) {
      Map<String, Object> map = new LinkedHashMap<>();
      if (ref.eventId() != null) {
        map.put("eventId", ref.eventId());
      }
      map.put("type", ref.type().name());
      map.put("id", ref.id());
      map.put("code", ref.code());
      result.add(map);
    }
    return result;
  }

  private AgentViews.ApprovalResult result(ToolApproval approval, ToolCall call,
                                           String message) {
    return new AgentViews.ApprovalResult(approval.id(), call.id(), approval.decision(),
        call.status(), approval.decidedAt(), approval.expiresAt(), message);
  }

  private static BusinessException alreadyDecided() {
    return new BusinessException(ErrorCode.APPROVAL_ALREADY_DECIDED, "审批已处理或已失效");
  }

  private static Long asLong(Object value) {
    if (value instanceof Number number) {
      return number.longValue();
    }
    if (value instanceof String text) {
      try {
        return Long.parseLong(text);
      } catch (NumberFormatException ignored) {
        return null;
      }
    }
    return null;
  }

  private static String truncate(String value, int max) {
    if (value == null) {
      return "";
    }
    return value.length() <= max ? value : value.substring(0, max);
  }

  private enum DecisionOutcome {
    APPROVED,
    REJECTED,
    RACE
  }

  private static final class StateRaceException extends RuntimeException {
    private StateRaceException() {
      super(null, null, false, false);
    }
  }

  private record Context(ToolApproval approval, ToolCall call, AgentRun run) {}

  private record Expired(long runId) {}
}
