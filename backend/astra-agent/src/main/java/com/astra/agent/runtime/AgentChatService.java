package com.astra.agent.runtime;

import com.astra.agent.approval.ApprovalDecision;
import com.astra.agent.approval.ToolApproval;
import com.astra.agent.approval.ToolApprovalRepository;
import com.astra.agent.run.AgentTraceEvent;
import com.astra.agent.run.AgentTraceEventRepository;
import com.astra.agent.run.AgentTraceService;
import com.astra.agent.run.AgentTraceType;
import com.astra.agent.run.ToolCall;
import com.astra.agent.run.ToolCallRepository;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.session.AgentContextRef;
import com.astra.agent.session.AgentMessage;
import com.astra.agent.session.AgentMessageRepository;
import com.astra.agent.session.AgentRun;
import com.astra.agent.session.AgentRunRepository;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.session.AgentSession;
import com.astra.agent.session.AgentSessionRepository;
import com.astra.agent.session.MessageRole;
import com.astra.agent.skill.SkillAdminService;
import com.astra.agent.support.AgentAccess;
import com.astra.agent.support.AgentLocks;
import com.astra.agent.support.AgentTransactions;
import com.astra.agent.view.AgentViews;
import com.astra.common.api.PageResult;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Session history, run creation and cancellation. Identity is always the server CurrentUser. */
@Service
public class AgentChatService {
  private static final int MAX_CONTEXT_REFS = 20;

  private final AgentSessionRepository sessions;
  private final AgentMessageRepository messages;
  private final AgentRunRepository runs;
  private final AgentTraceEventRepository traceEvents;
  private final ToolCallRepository toolCalls;
  private final ToolApprovalRepository approvals;
  private final PromptBuilder promptBuilder;
  private final com.astra.agent.tool.ToolRegistry toolRegistry;
  private final SkillAdminService skillAdminService;
  private final AgentRuntime runtime;
  private final AgentTraceService traces;
  private final AuditService audit;
  private final AgentLocks locks;
  private final AgentTransactions transactions;
  private final Clock clock;
  private final CurrentUserProvider users;

  public AgentChatService(AgentSessionRepository sessions, AgentMessageRepository messages,
                          AgentRunRepository runs, AgentTraceEventRepository traceEvents,
                          ToolCallRepository toolCalls, ToolApprovalRepository approvals,
                          PromptBuilder promptBuilder,
                          com.astra.agent.tool.ToolRegistry toolRegistry,
                          SkillAdminService skillAdminService,
                          AgentRuntime runtime, AgentTraceService traces, AuditService audit,
                          AgentLocks locks, AgentTransactions transactions, Clock clock, CurrentUserProvider users) {
    this.users = users;
    this.sessions = sessions;
    this.messages = messages;
    this.runs = runs;
    this.traceEvents = traceEvents;
    this.toolCalls = toolCalls;
    this.approvals = approvals;
    this.promptBuilder = promptBuilder;
    this.toolRegistry = toolRegistry;
    this.skillAdminService = skillAdminService;
    this.runtime = runtime;
    this.traces = traces;
    this.audit = audit;
    this.locks = locks;
    this.transactions = transactions;
    this.clock = clock;
  }

  public AgentViews.RunSummary active(CurrentUser actor) {
    AgentAccess.requireBusiness(actor);
    return runs.active(actor.userId(), false).map(AgentChatService::toSummary).orElse(null);
  }

  public PageResult<AgentViews.Session> listSessions(CurrentUser actor, int page, int pageSize) {
    AgentAccess.requireBusiness(actor);
    if (page < 1) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "page 必须大于等于 1");
    }
    if (pageSize < 1 || pageSize > 100) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "pageSize 必须在 1 到 100 之间");
    }
    long total = sessions.countByUserId(actor.userId());
    List<AgentSession> found = sessions.findByUserId(actor.userId(), (page - 1) * pageSize,
        pageSize);
    return new PageResult<>(found.stream().map(s -> visibleSession(actor, s)).toList(), page, pageSize,
        total);
  }

  public AgentViews.Session createSession(CurrentUser actor, String title,
                                          List<AgentContextRef> contextRefs, String requestId) {
    AgentAccess.requireBusiness(actor);
    String cleanTitle = title == null ? "" : title.trim();
    if (cleanTitle.isEmpty()) {
      cleanTitle = "新会话";
    }
    if (cleanTitle.length() > 200) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "title 不能超过 200 字");
    }
    List<AgentContextRef> refs = normalizeRefs(contextRefs);
    validateContext(actor, refs);
    String name = cleanTitle;
    return userTransaction(actor, () -> {
      requireIdle(actor);
      OffsetDateTime now = OffsetDateTime.now(clock);
      AgentSession session = sessions.insert(new AgentSession(0, actor.userId(), name, refs,
          now, now));
      audit.append(actor, new AuditService.Entry(AuditAction.AGENT_SESSION_CREATED,
          AuditTarget.AGENT_SESSION, session.id(), "", "创建 Agent 会话",
          AuditService.Result.SUCCESS, requestId));
      return toView(session);
    });
  }

  private <T> T userTransaction(CurrentUser actor, java.util.function.Supplier<T> action) {
    return locks.withLock("user:" + actor.userId(), () -> {
      for (int attempt = 1; ; attempt++) {
        try {
          return transactions.inTransaction(() -> {
            sessions.lockUserSessions(actor.userId());
            return action.get();
          });
        } catch (org.springframework.dao.PessimisticLockingFailureException ex) {
          if (attempt >= 3) throw new BusinessException(ErrorCode.AGENT_BUSY, "请稍后重试");
        }
      }
    });
  }

  private void requireIdle(CurrentUser actor) {
    if (runs.active(actor.userId(), true).isPresent()) {
      throw new BusinessException(ErrorCode.AGENT_RUN_ACTIVE, "已有进行中的 Agent 运行");
    }
  }

  public AgentViews.SessionDetail getSessionDetail(CurrentUser actor, long sessionId,
                                                   Long beforeMessageId) {
    AgentAccess.requireBusiness(actor);
    actor = AgentAccess.requireBusiness(users.requireActive(actor.userId()));
    if (beforeMessageId != null && beforeMessageId < 1) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "beforeMessageId 必须为正整数");
    }
    AgentSession session = sessions.findById(sessionId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Agent 会话不存在"));
    if (session.userId() != actor.userId()) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该 Agent 会话");
    }
    List<AgentMessage> fetched = new ArrayList<>(
        messages.findRecent(sessionId, beforeMessageId, 51));
    boolean hasOlder = fetched.size() > 50;
    if (hasOlder) {
      fetched = new ArrayList<>(fetched.subList(0, 50));
    }
    Collections.reverse(fetched);
    Long nextBefore = hasOlder && !fetched.isEmpty() ? fetched.get(0).id() : null;

    List<AgentRun> allRuns = runs.findBySessionId(sessionId);
    Map<Long, Long> outputRunIdByMessage = new HashMap<>();
    for (AgentRun run : allRuns) {
      if (run.outputMessageId() != null) {
        outputRunIdByMessage.put(run.outputMessageId(), run.id());
      }
    }
    Set<Long> pageMessageIds = new LinkedHashSet<>();
    for (AgentMessage message : fetched) {
      pageMessageIds.add(message.id());
    }
    Map<Long, AgentRun> related = new LinkedHashMap<>();
    for (AgentRun run : allRuns) {
      if (pageMessageIds.contains(run.inputMessageId())
          || (run.outputMessageId() != null && pageMessageIds.contains(run.outputMessageId()))) {
        related.put(run.id(), run);
      }
    }
    if (beforeMessageId == null) {
      runs.findActiveBySessionId(sessionId).ifPresent(active -> related.putIfAbsent(active.id(),
          active));
    }
    List<AgentRun> relatedRuns = new ArrayList<>(related.values());
    relatedRuns.sort((a, b) -> Long.compare(a.id(), b.id()));

    List<AgentViews.Message> messageViews = new ArrayList<>();
    for (AgentMessage message : fetched) {
      Long runId = message.role() == MessageRole.ASSISTANT
          ? outputRunIdByMessage.get(message.id()) : null;
      boolean visible = visible(actor, message.contextRefs(), runId);
      messageViews.add(new AgentViews.Message(message.id(), message.sessionId(), message.role(),
          visible ? message.content() : "引用已不可访问", runId,
          visible ? message.contextRefs() : List.of(), message.createdAt()));
    }
    List<AgentViews.RunSummary> runViews = relatedRuns.stream()
        .map(AgentChatService::toSummary).toList();
    return new AgentViews.SessionDetail(visibleSession(actor, session), messageViews, runViews, nextBefore);
  }

  private AgentViews.Session visibleSession(CurrentUser actor, AgentSession session) {
    return visible(actor, session.contextRefs(), null) ? toView(session)
        : new AgentViews.Session(session.id(), session.title(), List.of(),
            session.createdAt(), session.updatedAt());
  }

  private boolean visible(CurrentUser actor, List<AgentContextRef> refs, Long runId) {
    try {
      if (runId != null) {
        var run = owned(actor, runId);
        return !promptBuilder.project(actor, run, toolCalls.findByRunId(runId), traces.tail(runId)).redact();
      }
      validateContext(actor, refs);
      return true;
    } catch (BusinessException denied) {
      return false;
    }
  }

  public void deleteSession(CurrentUser actor, long sessionId, String requestId) {
    AgentAccess.requireBusiness(actor);
    userTransaction(actor, () -> {
      deleteSessionTx(actor, sessionId, requestId);
      return null;
    });
  }

  private void deleteSessionTx(CurrentUser actor, long sessionId, String requestId) {
    AgentSession session = sessions.findById(sessionId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Agent 会话不存在"));
    if (session.userId() != actor.userId()) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "无权删除该 Agent 会话");
    }
    locks.withLock(AgentLocks.sessionKey(sessionId), () -> {
      if (runs.findActiveBySessionId(sessionId).isPresent()) {
        throw new BusinessException(ErrorCode.CONFLICT, "存在进行中的运行，无法删除会话");
      }
      for (AgentRun run : runs.findBySessionId(sessionId)) {
        traceEvents.deleteByRunId(run.id());
        approvals.deleteByRunId(run.id());
        toolCalls.deleteByRunId(run.id());
      }
      runs.deleteBySessionId(sessionId);
      messages.deleteBySessionId(sessionId);
      sessions.deleteById(sessionId);
    });
    audit.append(actor, new AuditService.Entry(AuditAction.AGENT_SESSION_DELETED,
        AuditTarget.AGENT_SESSION, sessionId, "", "删除 Agent 会话",
        AuditService.Result.SUCCESS, requestId));
  }

  public AgentViews.RunCreated createRun(CurrentUser actor, long sessionId, String content,
                                         List<AgentContextRef> contextRefs, Long skillId,
                                         String requestId) {
    AgentAccess.requireBusiness(actor);
    if (content == null || content.trim().isEmpty()) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "提问内容不能为空");
    }
    String text = content.trim();
    if (text.length() > 500) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "提问内容不能超过 500 字");
    }
    AgentSession session = sessions.findById(sessionId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Agent 会话不存在"));
    if (session.userId() != actor.userId()) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该 Agent 会话");
    }
    List<AgentContextRef> requested = normalizeRefs(contextRefs);
    if (skillId != null) {
      skillAdminService.requireUsable(skillId);
    }
    OffsetDateTime now = OffsetDateTime.now(clock);
    record Created(AgentMessage message, AgentRun run, AgentSession previous) {}
    Created created = userTransaction(actor, () -> {
      requireIdle(actor);
      AgentSession latestSession = sessions.findById(sessionId)
          .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Agent 会话不存在"));
      if (latestSession.userId() != actor.userId()) {
        throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该 Agent 会话");
      }
      List<AgentContextRef> effective = contextRefs == null ? latestSession.contextRefs() : requested;
      validateContext(actor, effective);
      AgentMessage insertedMessage = messages.insert(new AgentMessage(0, sessionId,
          MessageRole.USER, text, null, effective, now));
      AgentRun insertedRun = runs.insert(new AgentRun(0, sessionId, actor.userId(), skillId,
          AgentRunStatus.RUNNING, insertedMessage.id(), null, effective, 0, null, null,
          now, null, now, now));
      sessions.update(new AgentSession(latestSession.id(), latestSession.userId(),
          latestSession.title(), effective, latestSession.createdAt(), now));
      return new Created(insertedMessage, insertedRun, latestSession);
    });
    if (!runtime.start(created.run().id(), sessionId, requestId)) {
      userTransaction(actor, () -> {
        if (runs.lock(created.run().id()).filter(r -> r.status() == AgentRunStatus.RUNNING
            && r.stepCount() == 0).isPresent()) {
          runs.deleteById(created.run().id());
          messages.deleteById(created.message().id());
          sessions.update(created.previous());
        }
        return null;
      });
      throw new BusinessException(ErrorCode.AGENT_BUSY, "Agent 繁忙，请稍后重试");
    }
    return new AgentViews.RunCreated(created.run().id(), created.message().id(), sessionId);
  }

  private AgentRun owned(CurrentUser actor, long runId) {
    AgentAccess.requireBusiness(actor);
    AgentRun run = runs.findById(runId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Agent 运行不存在"));
    if (run.userId() != actor.userId()) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该 Agent 运行");
    }
    return run;
  }

  public AgentRun requireOwnedRun(CurrentUser actor, long runId) {
    var run = owned(actor, runId);
    promptBuilder.project(AgentAccess.requireBusiness(users.requireActive(actor.userId())), run,
        toolCalls.findByRunId(runId), run.status().terminal() ? traces.tail(runId) : List.of());
    return run;
  }

  public List<AgentTraceEvent> visibleFrames(CurrentUser actor, long runId, List<AgentTraceEvent> frames) {
    var run = owned(actor, runId);
    var fresh = AgentAccess.requireBusiness(users.requireActive(actor.userId()));
    var snapshot = run.status().terminal() && (frames.isEmpty()
        || frames.get(frames.size() - 1).type() != AgentTraceType.RUN_FINISHED) ? traces.tail(runId) : frames;
    var calls = toolCalls.findByRunId(runId);
    var projection = !run.status().terminal() && !runtime.answerAccessible(run, fresh, calls)
        ? new AnswerProjection(true, null) : promptBuilder.project(fresh, run, calls, snapshot);
    return frames.stream().map(projection::apply).toList();
  }

  public AgentViews.RunDetail getRunDetail(CurrentUser actor, long runId) {
    AgentRun run = owned(actor, runId);
    var fresh = AgentAccess.requireBusiness(users.requireActive(actor.userId()));
    List<AgentTraceEvent> events = traceEvents.findByRunId(runId);
    var records = toolCalls.findByRunId(runId);
    var projection = !run.status().terminal() && !runtime.answerAccessible(run, fresh, records)
        ? new AnswerProjection(true, null) : promptBuilder.project(fresh, run, records, events);
    List<AgentViews.ToolCall> calls = new ArrayList<>();
    for (ToolCall call : records) {
      ToolApproval approval = approvals.findByToolCallId(call.id()).orElse(null);
      String argumentsSummary = "";
      try {
        argumentsSummary = toolRegistry.handler(call.toolName())
            .summarizeArguments(approval != null && approval.approvedArguments() != null
                ? approval.approvedArguments() : call.arguments());
        if (argumentsSummary == null) {
          argumentsSummary = "";
        }
      } catch (RuntimeException ignored) {
        argumentsSummary = "";
      }
      calls.add(new AgentViews.ToolCall(call.id(), call.toolName(), call.status(),
          call.readOnly(), projection.redact() ? "" : argumentsSummary,
          projection.redact() ? AnswerProjection.HIDDEN : call.resultSummary(),
          approval == null ? null : approval.id(),
          approval == null ? null : approval.expiresAt(),
          call.startedAt(), call.endedAt(), com.astra.agent.tool.WriteArguments.changed(
              call.arguments(), approval == null ? null : approval.approvedArguments())));
    }
    return new AgentViews.RunDetail(toSummary(run), events.stream().map(projection::apply).toList(), calls);
  }

  public AgentViews.RunSummary cancelRun(CurrentUser actor, long runId, String requestId) {
    AgentAccess.requireBusiness(actor);
    AgentRun found = runs.findById(runId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Agent 运行不存在"));
    if (found.userId() != actor.userId()) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "仅运行所属用户可取消运行");
    }
    AgentRun cancelled;
    try {
      cancelled = locks.withLock(AgentLocks.runKey(runId),
          () -> transactions.inTransaction(() -> cancelRunTx(actor, runId, requestId)));
    } catch (StateRaceException ex) {
      AgentRun latest = runs.findById(runId).orElse(null);
      if (latest == null) {
        throw new BusinessException(ErrorCode.NOT_FOUND, "Agent 运行不存在");
      }
      if (latest.status().terminal()) {
        throw new BusinessException(ErrorCode.CONFLICT, "运行已结束");
      }
      throw new BusinessException(ErrorCode.CONFLICT, "运行状态已变化，请重试");
    }
    runtime.markCancelled(runId);
    return toSummary(cancelled);
  }

  private AgentRun cancelRunTx(CurrentUser actor, long runId, String requestId) {
    AgentRun latest = runs.lock(runId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Agent 运行不存在"));
    if (latest.status().terminal()) {
      throw new BusinessException(ErrorCode.CONFLICT, "运行已结束");
    }
    OffsetDateTime now = OffsetDateTime.now(clock);
    for (ToolCall call : toolCalls.findByRunId(runId)) {
      if (call.status() == ToolCallStatus.PENDING_APPROVAL) {
        ToolApproval approval = approvals.findByToolCallId(call.id()).orElse(null);
        if (approval == null) {
          ToolCall cancelled = call.withStatus(ToolCallStatus.CANCELLED, now,
              "运行已取消，未执行", null, null);
          if (!toolCalls.updateIfStatus(cancelled, ToolCallStatus.PENDING_APPROVAL)) {
            throw new StateRaceException();
          }
          ensureToolResult(runId, cancelled);
          continue;
        }
        if (approval.pending()) {
          if (!approvals.decideIfPending(approval.id(), ApprovalDecision.REJECTED, now,
              "运行已取消")) {
            throw new StateRaceException();
          }
          ToolCall cancelled = call.withStatus(ToolCallStatus.CANCELLED, now,
              "运行已取消，未执行", null, null);
          if (!toolCalls.updateIfStatus(cancelled, ToolCallStatus.PENDING_APPROVAL)) {
            throw new StateRaceException();
          }
          audit.append(actor, new AuditService.Entry(AuditAction.AGENT_TOOL_REJECTED,
              AuditTarget.AGENT_TOOL_CALL, call.id(), call.toolName().wireName(),
              "取消运行关闭待审批工具", AuditService.Result.SUCCESS, requestId));
          ensureApprovalDecided(runId, approval.id(), ApprovalDecision.REJECTED,
              ToolCallStatus.CANCELLED);
          ensureToolResult(runId, cancelled);
          continue;
        }
        // Decision already recorded (e.g. approval won a race): only reconcile the tool row.
        ToolCall cancelled = call.withStatus(ToolCallStatus.CANCELLED, now,
            "运行已取消，未执行", null, null);
        if (!toolCalls.updateIfStatus(cancelled, ToolCallStatus.PENDING_APPROVAL)) {
          throw new StateRaceException();
        }
        ensureApprovalDecided(runId, approval.id(), approval.decision(),
            ToolCallStatus.CANCELLED);
        ensureToolResult(runId, cancelled);
      } else if (call.status() == ToolCallStatus.APPROVED) {
        ToolApproval approval = approvals.findByToolCallId(call.id()).orElse(null);
        ToolCall cancelled = call.withStatus(ToolCallStatus.CANCELLED, now,
            "运行已取消，未执行", null, null);
        if (!toolCalls.updateIfStatus(cancelled, ToolCallStatus.APPROVED)) {
          throw new StateRaceException();
        }
        if (approval != null) {
          ApprovalDecision decision = approval.decision();
          if (decision == null) {
            if (!approvals.decideIfPending(approval.id(), ApprovalDecision.REJECTED, now,
                "运行已取消")) {
              throw new StateRaceException();
            }
            decision = ApprovalDecision.REJECTED;
            audit.append(actor, new AuditService.Entry(AuditAction.AGENT_TOOL_REJECTED,
                AuditTarget.AGENT_TOOL_CALL, call.id(), call.toolName().wireName(),
                "取消运行关闭待审批工具", AuditService.Result.SUCCESS, requestId));
          }
          ensureApprovalDecided(runId, approval.id(), decision, ToolCallStatus.CANCELLED);
        }
        ensureToolResult(runId, cancelled);
      } else if (call.status() == ToolCallStatus.EXECUTING) {
        if (call.readOnly()) {
          var data = call.toolName() == com.astra.agent.tool.ToolName.SUMMARIZE_CONVERSATION
              ? com.astra.agent.tool.SummarizeConversationTool.interrupted(
                  call.arguments(), call.id(), traces.list(runId), "已停止读取") : null;
          var stopped = call.withStatus(ToolCallStatus.CANCELLED, now, "已停止读取", data, null);
          if (!toolCalls.updateIfStatus(stopped, ToolCallStatus.EXECUTING)) throw new StateRaceException();
          ensureToolResult(runId, stopped);
          continue;
        }
        throw new BusinessException(ErrorCode.CONFLICT, "写入工具正在执行，无法取消");
      } else if (!call.readOnly() && call.status() == ToolCallStatus.SUCCEEDED) {
        throw new BusinessException(ErrorCode.CONFLICT, "写入已提交，请查看执行结果");
      }
    }
    AgentRun target = latest.withStatus(AgentRunStatus.CANCELLED, now, null, null);
    if (!runs.updateIfStatus(target, latest.status())) {
      throw new StateRaceException();
    }
    traces.append(runId, AgentTraceType.RUN_FINISHED,
        payload("status", AgentRunStatus.CANCELLED.name()));
    audit.append(actor, new AuditService.Entry(AuditAction.AGENT_RUN_CANCELLED,
        AuditTarget.AGENT_RUN, runId, "session:" + latest.sessionId(), "取消 Agent 运行",
        AuditService.Result.SUCCESS, requestId));
    return target;
  }

  private void ensureApprovalDecided(long runId, long approvalId, ApprovalDecision decision,
                                     ToolCallStatus toolStatus) {
    boolean exists = traceEvents.findByRunId(runId).stream().anyMatch(e ->
        e.type() == AgentTraceType.APPROVAL_DECIDED
            && Long.valueOf(approvalId).equals(asLong(e.payload().get("approvalId"))));
    if (!exists) {
      traces.append(runId, AgentTraceType.APPROVAL_DECIDED, payload(
          "approvalId", approvalId,
          "decision", decision.name(),
          "toolStatus", toolStatus.name()));
    }
  }

  private void ensureToolResult(long runId, ToolCall call) {
    boolean exists = traceEvents.findByRunId(runId).stream().anyMatch(e ->
        e.type() == AgentTraceType.TOOL_RESULT
            && Long.valueOf(call.id()).equals(asLong(e.payload().get("toolCallId")))
            && isTerminalTraceStatus(e.payload().get("status")));
    if (!exists) {
      var result = payload(
          "toolCallId", call.id(),
          "toolName", call.toolName().wireName(),
          "status", call.status().name(),
          "resultSummary", call.resultSummary());
      if (call.resultData() != null && call.resultData().get("data") instanceof Map<?, ?> data
          && data.get("coverage") instanceof Map<?, ?> coverage) result.put("coverage", coverage);
      traces.append(runId, AgentTraceType.TOOL_RESULT, result);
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

  private static final class StateRaceException extends RuntimeException {
    private StateRaceException() {
      super(null, null, false, false);
    }
  }

  private void validateContext(CurrentUser actor, List<AgentContextRef> refs) {
    if (refs == null || refs.isEmpty()) {
      return;
    }
    try {
      promptBuilder.resolveContext(actor, refs);
    } catch (BusinessException ex) {
      if (ex.code() == ErrorCode.NOT_FOUND || ex.code() == ErrorCode.FORBIDDEN) {
        throw new BusinessException(ErrorCode.FORBIDDEN, "上下文引用不可访问");
      }
      throw ex;
    } catch (IllegalArgumentException ex) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "上下文引用无效");
    }
  }

  private static List<AgentContextRef> normalizeRefs(List<AgentContextRef> refs) {
    if (refs == null || refs.isEmpty()) {
      return List.of();
    }
    if (refs.size() > MAX_CONTEXT_REFS || refs.stream().anyMatch(java.util.Objects::isNull)) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "上下文引用不能超过 20 个");
    }
    return List.copyOf(new LinkedHashSet<>(refs));
  }

  static Map<String, Object> payload(Object... pairs) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i + 1 < pairs.length; i += 2) {
      if (pairs[i + 1] != null) {
        map.put(String.valueOf(pairs[i]), pairs[i + 1]);
      }
    }
    return map;
  }

  public static AgentViews.Session toView(AgentSession session) {
    return new AgentViews.Session(session.id(), session.title(), session.contextRefs(),
        session.createdAt(), session.updatedAt());
  }

  public static AgentViews.RunSummary toSummary(AgentRun run) {
    return new AgentViews.RunSummary(run.id(), run.sessionId(), run.status(), run.skillId(),
        run.startedAt(), run.endedAt(), run.errorCode(), run.errorMessage());
  }
}
