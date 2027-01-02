package com.astra.agent.approval;

import com.astra.agent.run.AgentTraceService;
import com.astra.agent.run.AgentTraceType;
import com.astra.agent.run.ToolCall;
import com.astra.agent.run.ToolCallRepository;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.session.AgentRun;
import com.astra.agent.session.AgentRunRepository;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.support.AgentAccess;
import com.astra.agent.support.AgentLocks;
import com.astra.agent.support.AgentTransactions;
import com.astra.agent.tool.WriteArguments;
import com.astra.agent.skill.SkillRepository;
import com.astra.agent.tool.ToolContext;
import com.astra.agent.tool.ToolExecutionResult;
import com.astra.agent.tool.ToolHandler;
import com.astra.agent.tool.ToolName;
import com.astra.agent.tool.ToolReference;
import com.astra.agent.tool.ToolRegistry;
import com.astra.agent.tool.ToolValidationException;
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
import org.springframework.stereotype.Service;

/**
 * Executes an approved write tool call exactly once. Claim + domain write + success state + audit
 * live in one transaction; a failure rolls back and is recorded separately as FAILED. The trace
 * events approval_decided/tool_result are appended by ApprovalService after this call returns.
 */
@Service
public class ApprovedToolExecutor {
  private final ToolCallRepository toolCalls;
  private final AgentRunRepository runs;
  private final ToolRegistry registry;
  private final AgentTraceService traces;
  private final AuditService audit;
  private final CurrentUserProvider currentUsers;
  private final AgentLocks locks;
  private final AgentTransactions transactions;
  private final Clock clock;
  private final ToolApprovalRepository approvals;
  private final SkillRepository skills;

  public ApprovedToolExecutor(ToolCallRepository toolCalls, AgentRunRepository runs,
                              ToolRegistry registry, AgentTraceService traces, AuditService audit,
                              CurrentUserProvider currentUsers, AgentLocks locks,
                              AgentTransactions transactions, Clock clock,
                              ToolApprovalRepository approvals, SkillRepository skills) {
    this.approvals = approvals;
    this.skills = skills;
    this.toolCalls = toolCalls;
    this.runs = runs;
    this.registry = registry;
    this.traces = traces;
    this.audit = audit;
    this.currentUsers = currentUsers;
    this.locks = locks;
    this.transactions = transactions;
    this.clock = clock;
  }

  Map<String, Object> validate(AgentRun run, ToolCall call, CurrentUser actor,
                               Map<String, Object> arguments, boolean proposal) {
    if (call.readOnly() || call.toolName().readOnly() || run.id() != call.runId()
        || run.skillId() != null && skills.findById(run.skillId())
            .filter(s -> s.enabled() && s.allowedTools().contains(call.toolName())).isEmpty()) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "工具不可用");
    }
    return WriteArguments.check(registry.handler(call.toolName()), actor, arguments, proposal);
  }

  public ToolExecutionOutcome execute(long toolCallId, long approvalId, String requestId) {
    ToolCall initial = toolCalls.findById(toolCallId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "工具调用不存在"));
    return locks.withLock(AgentLocks.runKey(initial.runId()),
        () -> transactions.inTransaction(() -> {
          runs.lock(initial.runId()).orElseThrow();
          return executeTx(toolCallId, approvalId, requestId);
        }));
  }

  private ToolExecutionOutcome executeTx(long toolCallId, long approvalId, String requestId) {
    ToolApproval approved = approvals.lock(approvalId).orElseThrow();
    ToolCall call = toolCalls.findById(toolCallId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "工具调用不存在"));
    if (call.status() != ToolCallStatus.APPROVED) {
      return outcome(false, call);
    }
    AgentRun run = runs.findById(call.runId())
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "运行不存在"));
    if (approved.toolCallId() != call.id() || approved.userId() != run.userId()
        || approved.decision() != ApprovalDecision.APPROVED || approved.approvedArguments() == null
        || approved.decidedAt() == null || !approved.decidedAt().isBefore(approved.expiresAt())) {
      throw new ToolExecutionFailure("缺少有效批准版本", null);
    }
    if (run.status() != AgentRunStatus.RUNNING && run.status() != AgentRunStatus.WAITING_APPROVAL) {
      OffsetDateTime now = OffsetDateTime.now(clock);
      ToolCall cancelled = call.withStatus(ToolCallStatus.CANCELLED, now,
          "运行已结束，未执行", null, null);
      if (!toolCalls.updateIfStatus(cancelled, ToolCallStatus.APPROVED)) {
        ToolCall latest = toolCalls.findById(toolCallId).orElse(cancelled);
        return new ToolExecutionOutcome(latest.id(), latest.runId(), latest.toolName(),
            latest.status(), false, latest.resultSummary(),
            latest.status() == ToolCallStatus.FAILED ? latest.errorMessage()
                : "运行已结束，未执行", List.of());
      }
      return new ToolExecutionOutcome(call.id(), call.runId(), call.toolName(),
          ToolCallStatus.CANCELLED, false, "运行已结束，未执行", "运行已结束，未执行", List.of());
    }
    // Reload the full current identity from core and recheck active business role.
    CurrentUser freshActor;
    try {
      freshActor = AgentAccess.requireBusiness(currentUsers.requireActive(run.userId()));
    } catch (BusinessException ex) {
      throw new ToolExecutionFailure(ex.getMessage(), ex);
    }
    if (freshActor.userId() != run.userId()) {
      throw new ToolExecutionFailure("审批人与运行所属用户不一致", null);
    }
    ToolHandler handler = registry.handler(call.toolName());
    Map<String, Object> args;
    try {
      args = validate(run, call, freshActor, approved.approvedArguments(), false);
    } catch (BusinessException ex) {
      throw new ToolExecutionFailure(ex.getMessage(), ex);
    } catch (ToolValidationException | IllegalArgumentException ex) {
      throw new ToolExecutionFailure(ex.getMessage(), ex);
    }
    OffsetDateTime now = OffsetDateTime.now(clock);
    ToolCall executing = call.withStatus(ToolCallStatus.EXECUTING, now, call.resultSummary(),
        null, null);
    if (!toolCalls.updateIfStatus(executing, ToolCallStatus.APPROVED)) {
      return outcome(false, toolCalls.findById(toolCallId).orElse(executing));
    }
    ensureToolCallTrace(executing);
    ToolExecutionResult result;
    try {
      result = handler.execute(new ToolContext(freshActor, call.runId(), call.id(), approvalId),
          args);
      if (!result.success()) {
        throw new ToolExecutionFailure(
            result.errorMessage() == null ? "工具执行失败" : result.errorMessage(), null);
      }
    } catch (BusinessException ex) {
      throw new ToolExecutionFailure(ex.getMessage(), ex);
    } catch (ToolValidationException | IllegalArgumentException ex) {
      throw new ToolExecutionFailure(ex.getMessage(), ex);
    } catch (ToolExecutionFailure ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new ToolExecutionFailure("工具执行失败", ex);
    }
    Map<String, Object> stored = new LinkedHashMap<>();
    stored.put("data", result.data());
    stored.put("refs", refsToMaps(result.refs()));
    String summary = truncate(result.summary(), 1000);
    ToolCall succeeded = executing.withStatus(ToolCallStatus.SUCCEEDED,
        OffsetDateTime.now(clock), summary, stored, null);
    if (!toolCalls.updateIfStatus(succeeded, ToolCallStatus.EXECUTING)) {
      // The business write above participates in this transaction and must be rolled back.
      throw new ToolExecutionFailure("工具状态已变化，执行已回滚", null);
    }
    audit.append(freshActor, new AuditService.Entry(AuditAction.AGENT_TOOL_EXECUTED,
        AuditTarget.AGENT_TOOL_CALL, succeeded.id(), succeeded.toolName().wireName(),
        "执行写入工具 " + succeeded.toolName().wireName() + "：成功",
        AuditService.Result.SUCCESS, requestId));
    return new ToolExecutionOutcome(call.id(), call.runId(), call.toolName(),
        ToolCallStatus.SUCCEEDED, true, summary, null, result.refs());
  }

  public ToolExecutionOutcome markFailed(long toolCallId, String safeMessage, String requestId) {
    ToolCall initial = toolCalls.findById(toolCallId).orElse(null);
    if (initial == null) {
      return new ToolExecutionOutcome(toolCallId, 0, ToolName.ANALYZE_EVENT,
          ToolCallStatus.FAILED, false, safeMessage, safeMessage, List.of());
    }
    return locks.withLock(AgentLocks.runKey(initial.runId()),
        () -> transactions.inTransaction(
            () -> markFailedTx(toolCallId, safeMessage, requestId)));
  }

  private ToolExecutionOutcome markFailedTx(long toolCallId, String safeMessage,
                                            String requestId) {
    ToolCall call = toolCalls.findById(toolCallId).orElse(null);
    if (call == null) {
      return new ToolExecutionOutcome(toolCallId, 0, ToolName.ANALYZE_EVENT,
          ToolCallStatus.FAILED, false, safeMessage, safeMessage, List.of());
    }
    if (call.status() == ToolCallStatus.SUCCEEDED || call.status() == ToolCallStatus.FAILED
        || call.status() == ToolCallStatus.CANCELLED || call.status() == ToolCallStatus.REJECTED) {
      return outcome(false, call);
    }
    String message = truncate(safeMessage == null || safeMessage.isBlank()
        ? "工具执行失败" : safeMessage, 500);
    OffsetDateTime now = OffsetDateTime.now(clock);
    ToolCall failed = call.withStatus(ToolCallStatus.FAILED, now, message, null, message);
    boolean updated = toolCalls.updateIfStatus(failed, ToolCallStatus.APPROVED);
    if (!updated) {
      updated = toolCalls.updateIfStatus(failed, ToolCallStatus.EXECUTING);
    }
    if (!updated) {
      ToolCall latest = toolCalls.findById(toolCallId).orElse(failed);
      return outcome(false, latest);
    }
    ensureToolCallTrace(failed);
    audit.append(null, new AuditService.Entry(AuditAction.AGENT_TOOL_EXECUTED,
        AuditTarget.AGENT_TOOL_CALL, failed.id(), failed.toolName().wireName(),
        "执行写入工具 " + failed.toolName().wireName() + "：失败",
        AuditService.Result.FAILED, requestId));
    return new ToolExecutionOutcome(failed.id(), failed.runId(), failed.toolName(),
        ToolCallStatus.FAILED, false, failed.resultSummary(), message, List.of());
  }

  private ToolExecutionOutcome outcome(boolean executedNow, ToolCall call) {
    return new ToolExecutionOutcome(call.id(), call.runId(), call.toolName(), call.status(),
        executedNow, call.resultSummary(),
        call.status() == ToolCallStatus.FAILED ? call.errorMessage() : null, List.of());
  }

  private void ensureToolCallTrace(ToolCall call) {
    boolean exists = traces.list(call.runId()).stream().anyMatch(e ->
        e.type() == AgentTraceType.TOOL_CALL
            && Long.valueOf(call.id()).equals(asLong(e.payload().get("toolCallId"))));
    if (!exists) {
      Map<String, Object> payload = new LinkedHashMap<>();
      payload.put("toolCallId", call.id());
      payload.put("toolName", call.toolName().wireName());
      payload.put("readOnly", call.readOnly());
      payload.put("argumentsSummary",
          registry.handler(call.toolName()).summarizeArguments(call.arguments()));
      traces.append(call.runId(), AgentTraceType.TOOL_CALL, payload);
    }
  }

  static List<Map<String, Object>> refsToMaps(List<ToolReference> refs) {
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
}
