package com.astra.agent.runtime;

import com.astra.agent.approval.ToolApproval;
import com.astra.agent.approval.ToolApprovalRepository;
import com.astra.agent.config.AgentProperties;
import com.astra.agent.model.ModelConfigService;
import com.astra.agent.model.RuntimeModelConfig;
import com.astra.agent.run.AgentTraceService;
import com.astra.agent.run.AgentTraceType;
import com.astra.agent.run.ToolCall;
import com.astra.agent.run.ToolCallRepository;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.session.AgentMessage;
import com.astra.agent.session.AgentMessageRepository;
import com.astra.agent.session.AgentRun;
import com.astra.agent.session.AgentRunRepository;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.session.AgentSession;
import com.astra.agent.session.AgentSessionRepository;
import com.astra.agent.session.MessageRole;
import com.astra.agent.skill.Skill;
import com.astra.agent.skill.SkillRepository;
import com.astra.agent.support.AgentAccess;
import com.astra.agent.support.AgentJson;
import com.astra.agent.support.AgentLocks;
import com.astra.agent.support.AgentTransactions;
import com.astra.agent.tool.ToolArgumentValidator;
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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * Single Agent harness loop. Runs on the bounded agentRunExecutor; a write tool pauses the run
 * with no worker thread held and resumes after the approval decision. All user-visible events are
 * persisted before they are published by {@link AgentTraceService}.
 */
@Service
public class AgentRuntime implements RunResumeTrigger {
  private static final Logger log = LoggerFactory.getLogger(AgentRuntime.class);

  private final AgentRunRepository runs;
  private final AgentSessionRepository sessions;
  private final AgentMessageRepository messages;
  private final ToolCallRepository toolCalls;
  private final ToolApprovalRepository approvals;
  private final SkillRepository skills;
  private final AgentTraceService traces;
  private final PromptBuilder promptBuilder;
  private final ToolRegistry registry;
  private final LlmClient llmClient;
  private final ModelConfigService modelConfigService;
  private final CurrentUserProvider currentUsers;
  private final AuditService audit;
  private final AgentProperties properties;
  private final AgentLocks locks;
  private final AgentTransactions transactions;
  private final Clock clock;
  private final ObjectMapper json;
  private final Executor executor;
  private final Set<Long> cancelledRuns = ConcurrentHashMap.newKeySet();
  private final Map<Long, LlmClient.LlmStream> streams = new ConcurrentHashMap<>();
  private final Map<Long, List<AnswerFacts.Item>> answering = new ConcurrentHashMap<>();
  private final Set<Long> longRuns = ConcurrentHashMap.newKeySet();
  private final Map<Long, Long> startedMillis = new ConcurrentHashMap<>();
  private final Map<Long, Long> pausedUsedNanos = new ConcurrentHashMap<>();

  /** P0 is single-instance: at startup no worker can own a run from the previous process. */
  @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
  public void recoverInterruptedRuns() {
    for (AgentRun previous : runs.activeRuns()) {
      long id = previous.id();
      locks.withLock(AgentLocks.runKey(id), () -> transactions.inTransaction(() -> {
        AgentRun run = runs.lock(id).orElse(null);
        if (run == null || !run.status().active()) return;
        var calls = toolCalls.findByRunId(id);
        if (run.status() == AgentRunStatus.WAITING_APPROVAL && calls.stream()
            .anyMatch(c -> c.status() == ToolCallStatus.PENDING_APPROVAL
                && approvals.findByToolCallId(c.id()).filter(ToolApproval::pending).isPresent())) {
          long waiting = calls.stream().filter(c -> !c.readOnly())
              .map(c -> approvals.findByToolCallId(c.id()).orElse(null))
              .filter(a -> a != null && a.decidedAt() != null)
              .mapToLong(a -> java.time.Duration.between(a.createdAt(), a.decidedAt()).toNanos()).sum();
          long used = java.time.Duration.between(run.startedAt(), run.updatedAt()).toNanos() - waiting;
          pausedUsedNanos.put(id, Math.max(0L, used));
          if (calls.stream().anyMatch(c -> c.toolName() == ToolName.SUMMARIZE_CONVERSATION)) longRuns.add(id);
          return;
        }
        for (var call : calls) {
          if (!call.status().terminal()) {
            var data = call.toolName() == ToolName.SUMMARIZE_CONVERSATION
                ? com.astra.agent.tool.SummarizeConversationTool.interrupted(
                    call.arguments(), call.id(), traces.list(id), "服务重启，执行中止") : null;
            var stopped = call.withStatus(ToolCallStatus.FAILED, OffsetDateTime.now(clock),
                "服务重启，执行中止", data, "服务重启，执行中止");
            if (toolCalls.updateIfStatus(stopped, call.status())) appendToolResultTrace(stopped, List.of());
          }
        }
        failRun(run, ErrorCode.INTERNAL_ERROR, "服务重启，运行已中止", false, "", List.of(), 0L);
      }));
    }
  }

  public AgentRuntime(AgentRunRepository runs, AgentSessionRepository sessions,
                      AgentMessageRepository messages, ToolCallRepository toolCalls,
                      ToolApprovalRepository approvals, SkillRepository skills,
                      AgentTraceService traces, PromptBuilder promptBuilder, ToolRegistry registry,
                      LlmClient llmClient, ModelConfigService modelConfigService,
                      CurrentUserProvider currentUsers, AuditService audit,
                      AgentProperties properties, AgentLocks locks,
                      AgentTransactions transactions, Clock clock, ObjectMapper json,
                      @Qualifier("agentRunExecutor") Executor executor) {
    this.runs = runs;
    this.sessions = sessions;
    this.messages = messages;
    this.toolCalls = toolCalls;
    this.approvals = approvals;
    this.skills = skills;
    this.traces = traces;
    this.promptBuilder = promptBuilder;
    this.registry = registry;
    this.llmClient = llmClient;
    this.modelConfigService = modelConfigService;
    this.currentUsers = currentUsers;
    this.audit = audit;
    this.properties = properties;
    this.locks = locks;
    this.transactions = transactions;
    this.clock = clock;
    this.json = json;
    this.executor = executor;
  }

  /** Submits a new run. Returns false when the bounded executor rejects the task. */
  public boolean start(long runId, long sessionId, String requestId) {
    cancelledRuns.remove(runId);
    pausedUsedNanos.remove(runId);
    try {
      executor.execute(() -> executeRun(runId, sessionId, requestId, false));
      return true;
    } catch (RejectedExecutionException ex) {
      return false;
    } catch (RuntimeException ex) {
      return false;
    }
  }

  @Override
  public void resume(long runId, String requestId) {
    try {
      executor.execute(() -> executeRun(runId, null, requestId, true));
    } catch (RuntimeException ex) {
      log.warn("Agent resume submission rejected for run {}", runId);
      AgentRun run = runs.findById(runId).orElse(null);
      if (run != null && run.status() == AgentRunStatus.WAITING_APPROVAL) {
        failRun(run, ErrorCode.AGENT_BUSY, "Agent 繁忙，请稍后重试", true, "", List.of(), 0L);
      }
      cleanupBudget(runId);
    }
  }

  public void markCancelled(long runId) {
    cancelledRuns.add(runId);
    var stream = streams.remove(runId);
    if (stream != null) stream.close();
    cleanupBudget(runId);
  }

  public boolean isCancelled(long runId) {
    return cancelledRuns.contains(runId);
  }

  private void executeRun(long runId, Long startedSessionId, String requestId, boolean resumeMode) {
    AgentRun run = runs.findById(runId).orElse(null);
    if (run == null) {
      cleanupBudget(runId);
      return;
    }
    if (resumeMode) {
      AgentRun latest = runs.findById(runId).orElse(null);
      if (latest == null || latest.status() != AgentRunStatus.WAITING_APPROVAL
          || toolCalls.findByRunId(runId).stream().anyMatch(c -> !c.status().terminal())) {
        return;
      }
      if (cancelledRuns.contains(runId)) {
        cleanupBudget(runId);
        return;
      }
      AgentRun running = latest.withStatus(AgentRunStatus.RUNNING, OffsetDateTime.now(clock),
          null, null);
      if (!runs.updateIfStatus(running, AgentRunStatus.WAITING_APPROVAL)) {
        return;
      }
      run = runs.findById(runId).orElse(running);
    } else {
      if (run.status() != AgentRunStatus.RUNNING) {
        cleanupBudget(runId);
        return;
      }
      long sessionId = startedSessionId == null ? run.sessionId() : startedSessionId;
      traces.append(runId, AgentTraceType.RUN_STARTED,
          payload("runId", runId, "sessionId", sessionId));
      traces.append(runId, AgentTraceType.STATUS, payload("status", "thinking"));
      audit.append(null, new AuditService.Entry(AuditAction.AGENT_RUN_STARTED,
          AuditTarget.AGENT_RUN, runId, "session:" + run.sessionId(),
          "发起 Agent 运行", AuditService.Result.SUCCESS, requestId));
    }

    long sliceStart = System.nanoTime();
    startedMillis.put(runId, clock.millis());
    ToolFailureStreak failures = new ToolFailureStreak();
    AnswerSelection selection = null;
    AnswerSelection.Result answer = null;
    boolean waitForApproval = false;
    try {
      while (true) {
        run = runs.findById(runId).orElse(null);
        if (run == null || run.status() != AgentRunStatus.RUNNING) {
          return;
        }
        if (cancelledRuns.contains(runId)) {
          return;
        }
        if (timeoutExceeded(runId, sliceStart)) {
          timeoutRun(run, sliceStart);
          return;
        }
        if (run.stepCount() >= Math.min(16, Math.max(1, properties.getMaxSteps()))) {
          failRun(run, ErrorCode.INTERNAL_ERROR, "超过最大执行步数", false, "", List.of(),
              sliceStart);
          return;
        }

        CurrentUser actor;
        try {
          actor = AgentAccess.requireBusiness(currentUsers.requireActive(run.userId()));
        } catch (BusinessException ex) {
          failRun(run, ex.code(), ex.getMessage(), false, "", List.of(), sliceStart);
          return;
        }

        Skill skill = null;
        List<ToolName> allowedTools;
        if (run.skillId() != null) {
          Skill found = skills.findById(run.skillId()).orElse(null);
          if (found == null || !found.enabled()) {
            failRun(run, ErrorCode.VALIDATION_ERROR, "Skill 不存在或已停用", false, "", List.of(),
                sliceStart);
            return;
          }
          skill = found;
          allowedTools = found.allowedTools();
        } else {
          allowedTools = List.of(ToolName.values());
        }

        RuntimeModelConfig config;
        try {
          config = modelConfigService.loadRuntime();
        } catch (BusinessException ex) {
          failRun(run, ex.code(), ex.getMessage(), false, "", List.of(), sliceStart);
          return;
        }

        var priorCalls = toolCalls.findByRunId(run.id());
        if (selection == null) {
          promptBuilder.references(actor, run.contextRefs(), priorCalls);
          if (properties.isAnswerItemsEnabled() && !priorCalls.isEmpty()) {
            String question = messages.findById(run.inputMessageId()).orElseThrow().content();
            if (AnswerSelection.applicable(priorCalls, question)) {
              var scope = promptBuilder.answers.scope(priorCalls);
              if (!scope.links().isEmpty() || priorCalls.stream().anyMatch(c ->
                  c.toolName() == ToolName.QUERY_WORKBENCH && "EVENT".equals(c.arguments().get("type")))) {
                selection = new AnswerSelection(json, promptBuilder.answers, scope, actor, question, clock, skill);
              }
            }
          }
        }
        Phase phase = selection == null ? Phase.NORMAL : answer == null ? Phase.SELECT : Phase.ANSWER;
        if (phase == Phase.ANSWER && !answerAccessible(run, actor, priorCalls)) throw AnswerSelection.invalid();
        List<LlmMessage> llmMessages = switch (phase) {
          case NORMAL -> buildMessages(run, actor, skill);
          case SELECT -> selection.messages();
          case ANSWER -> answer.messages();
        };
        int step = run.stepCount() + 1;
        AgentRun withStep = run.withStepCount(step, OffsetDateTime.now(clock));
        if (!runs.updateIfStatus(withStep, AgentRunStatus.RUNNING)) {
          return;
        }
        run = runs.findById(runId).orElse(withStep);

        StepResult stepResult;
        try {
          stepResult = phase == Phase.NORMAL
              ? invokeModel(runId, config, llmMessages, allowedTools, sliceStart)
              : invokeOnce(runId, config, llmMessages, List.of(), sliceStart, phase);
        } catch (BusinessException ex) {
          failRun(run, ex.code(), ex.getMessage(), false, "", List.of(), sliceStart);
          return;
        }
        if (stepResult.cancelled()) {
          return;
        }
        if (timeoutExceeded(runId, sliceStart)) {
          timeoutRun(run, sliceStart);
          return;
        }
        if (stepResult.failure() != null) {
          LlmStreamEvent.Failed failure = stepResult.failure();
          ErrorCode code = parseErrorCode(failure.code());
          failRun(run, code, "模型服务暂时不可用",
              failure.retryable(), phase == Phase.NORMAL ? stepResult.text() : "", List.of(), sliceStart);
          return;
        }
        if (phase == Phase.SELECT) {
          var fresh = AgentAccess.requireBusiness(currentUsers.requireActive(run.userId()));
          answer = selection.verify(fresh, stepResult.text());
          answering.put(runId, answer.items());
          if (!answer.notice().isEmpty()) {
            appendWhileRunning(runId, AgentTraceType.STATUS, payload("status", "thinking", "message", answer.notice()));
            if (answer.items().isEmpty()) {
              finalizeSuccess(run, answer.notice(), requestId, sliceStart, null);
              return;
            }
            appendWhileRunning(runId, AgentTraceType.TEXT_DELTA, payload("delta", answer.notice()));
          }
          continue;
        }
        List<LlmToolCall> calls = stepResult.toolCalls();
        if (calls.isEmpty()) {
          String text = answer == null ? stepResult.text() : answer.notice() + stepResult.text();
          finalizeSuccess(run, text, requestId, sliceStart, answer == null ? null : answer.items());
          return;
        }

        boolean paused = false;
        for (LlmToolCall call : calls) {
          if (cancelledRuns.contains(runId)) {
            return;
          }
          AgentRun current = runs.findById(runId).orElse(null);
          if (current == null || current.status() != AgentRunStatus.RUNNING) {
            return;
          }
          if (timeoutExceeded(runId, sliceStart)) {
            timeoutRun(current, sliceStart);
            return;
          }
          HandleResult handled = handleToolCall(current, actor, allowedTools, call, failures, sliceStart);
          if (handled == HandleResult.REPEATED_FAILURE) {
            stopRepeatedFailure(current, sliceStart);
            return;
          }
          if (handled == HandleResult.PAUSED) {
            paused = true;
            break;
          }
          if (handled == HandleResult.STOPPED) {
            return;
          }
        }
        if (paused) {
          waitForApproval = true;
          return;
        }
      }
    } catch (BusinessException ex) {
      AgentRun latest = runs.findById(runId).orElse(null);
      if (latest != null && latest.status() == AgentRunStatus.RUNNING) {
        failRun(latest, ex.code(), ex.getMessage(), false, "", List.of(), sliceStart);
      }
    } catch (RuntimeException ex) {
      log.debug("Agent run {} failed unexpectedly", runId);
      AgentRun latest = runs.findById(runId).orElse(null);
      if (latest != null && latest.status() == AgentRunStatus.RUNNING) {
        failRun(latest, ErrorCode.INTERNAL_ERROR, "运行执行异常", false, "", List.of(),
            sliceStart);
      }
    } finally {
      answering.remove(runId);
      if (!waitForApproval && startedMillis.containsKey(runId)
          && runs.findById(runId).filter(r -> r.status().active()).isEmpty()) {
        cleanupBudget(runId);
      }
    }
  }

  private StepResult invokeModel(long runId, RuntimeModelConfig config,
                                 List<LlmMessage> baseMessages, List<ToolName> allowedTools,
                                 long sliceStart) {
    List<LlmToolDefinition> tools = registry.llmDefinitions(allowedTools);
    for (int attempt = 0; attempt < 2; attempt++) {
      StepResult result = invokeOnce(runId, config, baseMessages, tools, sliceStart, Phase.NORMAL);
      if (result.failure() == null || !result.failure().retryable() || result.producedAny()
          || result.cancelled()) {
        return result;
      }
      // One retry only for connection-level failure before any content/tool delta.
    }
    return StepResult.failed(new LlmStreamEvent.Failed("LLM_UPSTREAM_ERROR", "模型服务暂时不可用",
        true));
  }

  private enum Phase { NORMAL, SELECT, ANSWER }

  boolean answerAccessible(AgentRun run, CurrentUser actor, List<ToolCall> calls) {
    var items = answering.get(run.id());
    return items == null || !promptBuilder.answers.recheck(actor, promptBuilder.answers.scope(calls), items)
        .lostAccess();
  }

  private void emitSentence(long runId, String sentence) {
    AnswerSelection.checkText(sentence);
    var run = runs.findById(runId).orElseThrow();
    if (run.status() != AgentRunStatus.RUNNING) return;
    var actor = AgentAccess.requireBusiness(currentUsers.requireActive(run.userId()));
    if (!answerAccessible(run, actor, toolCalls.findByRunId(runId))) throw AnswerSelection.invalid();
    appendWhileRunning(runId, AgentTraceType.TEXT_DELTA, payload("delta", sentence));
  }

  private StepResult invokeOnce(long runId, RuntimeModelConfig config,
                                 List<LlmMessage> baseMessages, List<LlmToolDefinition> tools,
                                 long sliceStart, Phase phase) {
    long remaining = remainingNanos(runId, sliceStart);
    if (remaining <= 0) return StepResult.failed(
        new LlmStreamEvent.Failed("TIMEOUT", "运行超时", false));
    int timeout = (int) Math.min(config.timeoutSeconds(), (remaining + 999_999_999L) / 1_000_000_000L);
    LlmRequest request = new LlmRequest(config.model(), baseMessages, tools,
        config.temperature(), config.maxTokens(), timeout);
    LlmConnection connection = new LlmConnection(config.baseUrl(), config.apiKey());
    StringBuilder text = new StringBuilder();
    Map<Integer, ToolCallBuilder> builders = new TreeMap<>();
    boolean producedAny = false;
    LlmStreamEvent.Failed failure = null;
    boolean cancelled = false;
    boolean complete = false;
    int sent = 0;
    try (LlmClient.LlmStream stream = llmClient.stream(connection, request)) {
      streams.put(runId, stream);
      while (true) {
        if (cancelledRuns.contains(runId)) {
          cancelled = true;
          break;
        }
        LlmStreamEvent event = stream.nextEvent();
        if (cancelledRuns.contains(runId) || timeoutExceeded(runId, sliceStart)) break;
        if (event == null) {
          break;
        }
        if (event instanceof LlmStreamEvent.TextDelta delta) {
          if (!delta.delta().isEmpty()) {
            producedAny = true;
            text.append(delta.delta());
            if (phase == Phase.NORMAL) {
              appendWhileRunning(runId, AgentTraceType.TEXT_DELTA, payload("delta", delta.delta()));
            } else {
              if (text.length() > 8L * config.maxTokens()) throw AnswerSelection.invalid();
              // Hold incomplete sentences so a split identifier/JSON fragment cannot escape.
              if (phase == Phase.ANSWER && "。！？\n".indexOf(text.charAt(text.length() - 1)) >= 0) {
                String sentence = text.substring(sent);
                emitSentence(runId, sentence);
                sent = text.length();
              }
            }
          }
        } else if (event instanceof LlmStreamEvent.ToolCallDelta toolDelta) {
          if (phase != Phase.NORMAL) throw AnswerSelection.invalid();
          producedAny = true;
          ToolCallBuilder builder = builders.computeIfAbsent(toolDelta.index(),
              ignored -> new ToolCallBuilder());
          builder.merge(toolDelta);
        } else if (event instanceof LlmStreamEvent.Completed end) {
          complete = "stop".equals(end.finishReason());
          break;
        } else if (event instanceof LlmStreamEvent.Failed failed) {
          failure = failed;
          break;
        }
      }
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      failure = new LlmStreamEvent.Failed("LLM_UPSTREAM_ERROR", "模型服务暂时不可用", true);
    } finally {
      streams.remove(runId);
    }
    if (cancelled || cancelledRuns.contains(runId)) {
      return new StepResult("", List.of(), null, true, producedAny);
    }
    if (failure != null) {
      if (text.length() > 0) {
        return new StepResult(text.toString(), List.of(), failure, false, true);
      }
      return new StepResult("", List.of(), failure, false, producedAny);
    }
    if (phase != Phase.NORMAL && !timeoutExceeded(runId, sliceStart)) {
      if (!complete || text.toString().isBlank()) throw AnswerSelection.invalid();
      if (phase == Phase.ANSWER && sent < text.length()) {
        String tail = text.substring(sent);
        emitSentence(runId, tail);
      }
    }
    List<LlmToolCall> calls = new ArrayList<>();
    int synthetic = 0;
    for (ToolCallBuilder builder : builders.values()) {
      synthetic++;
      calls.add(builder.build(runId, synthetic));
    }
    return new StepResult(text.toString(), calls, null, false, producedAny);
  }

  private List<LlmMessage> buildMessages(AgentRun run, CurrentUser actor, Skill skill) {
    List<AgentMessage> all = messages.findRecent(run.sessionId(), null, 20);
    Map<Long, AgentRun> outputs = new java.util.HashMap<>();
    for (var prior : runs.findBySessionId(run.sessionId())) {
      if (prior.outputMessageId() != null) outputs.put(prior.outputMessageId(), prior);
    }
    List<AgentMessage> history = new ArrayList<>();
    for (int i = all.size() - 1; i >= 0; i--) {
      AgentMessage message = all.get(i);
      if (message.role() == MessageRole.ASSISTANT) {
        var prior = outputs.get(message.id());
        if (prior == null || prior.status() != AgentRunStatus.SUCCEEDED) continue;
        try {
          if (promptBuilder.project(actor, prior, toolCalls.findByRunId(prior.id()),
              traces.tail(prior.id())).redact()) continue;
        } catch (BusinessException revoked) {
          continue;
        }
      }
      if (message.id() <= run.inputMessageId()) {
        history.add(message);
      }
    }
    List<LlmMessage> result = new ArrayList<>(
        promptBuilder.build(actor, run.contextRefs(), skill, history));
    for (ToolCall call : toolCalls.findByRunId(run.id())) {
      String callId = callId(call.id());
      var approved = call.readOnly() ? null : approvals.findByToolCallId(call.id())
          .map(ToolApproval::approvedArguments).orElse(null);
      LlmMessage assistant = LlmMessage.assistantToolCalls(List.of(new LlmToolCall(
          callId, call.toolName().wireName(), AgentJson.write(json,
              approved == null ? call.arguments() : approved))));
      result.add(assistant);
      result.add(LlmMessage.tool(callId, call.toolName().wireName(), ToolTranscript.encode(json, call)));
    }
    return result;
  }

  private void stopRepeatedFailure(AgentRun run, long sliceStart) {
    locks.withLock(AgentLocks.runKey(run.id()), () -> transactions.inTransaction(() -> {
      if (cancelledRuns.contains(run.id())) {
        return;
      }
      if (timeoutExceeded(run.id(), sliceStart)) {
        timeoutRun(run, sliceStart);
        return;
      }
      failRun(run, ErrorCode.INTERNAL_ERROR, "工具重复失败，已停止执行", false, "", List.of(),
          sliceStart);
    }));
  }

  private HandleResult handleToolCall(AgentRun run, CurrentUser actor, List<ToolName> allowedTools,
                                      LlmToolCall call, ToolFailureStreak failures, long sliceStart) {
    ToolName toolName = ToolName.find(call.name())
        .orElseThrow(() -> new BusinessException(ErrorCode.VALIDATION_ERROR,
            "模型请求了未注册的 Tool"));
    OffsetDateTime now = OffsetDateTime.now(clock);
    ToolHandler handler = registry.handler(toolName);

    Map<String, Object> arguments = parseArguments(call.argumentsJson());
    if (arguments == null) {
      String error = "参数不是有效的 JSON 对象";
      ToolCall failed = toolCalls.insert(new ToolCall(0, run.id(), toolName, Map.of(),
          ToolCallStatus.FAILED, toolName.readOnly(), error, null, error, now, null, now));
      appendToolCallTrace(failed);
      appendToolResultTrace(failed, List.of());
      return HandleResult.after(failed, failures);
    }

    String argumentsSummary = safeArgumentSummary(handler, arguments);
    if (!allowedTools.contains(toolName)) {
      String error = "工具不在当前 Skill 允许列表内";
      ToolCall failed = toolCalls.insert(new ToolCall(0, run.id(), toolName, arguments,
          ToolCallStatus.FAILED, toolName.readOnly(), error, null, error, now, null, now));
      appendToolCallTrace(failed, argumentsSummary);
      appendToolResultTrace(failed, List.of());
      return HandleResult.after(failed, failures);
    }

    String validationError = validateArguments(run, actor, handler, arguments);
    if (validationError != null) {
      ToolCall failed = toolCalls.insert(new ToolCall(0, run.id(), toolName, arguments,
          ToolCallStatus.FAILED, toolName.readOnly(), truncate(validationError, 1000), null,
          truncate(validationError, 500), now, null, now));
      appendToolCallTrace(failed, argumentsSummary);
      appendToolResultTrace(failed, List.of());
      return HandleResult.after(failed, failures);
    }

    if (toolName.readOnly()) {
      if (toolName == ToolName.SUMMARIZE_CONVERSATION) longRuns.add(run.id());
      ToolCall result = executeReadOnly(run, actor, handler, arguments, argumentsSummary, sliceStart);
      if (timeoutExceeded(run.id(), sliceStart)) {
        timeoutRun(run, sliceStart);
        return HandleResult.STOPPED;
      }
      if (toolName == ToolName.SUMMARIZE_CONVERSATION && result.status() == ToolCallStatus.FAILED
          && result.resultData() != null) {
        failRun(run, ErrorCode.INTERNAL_ERROR, result.resultSummary(), false, "", List.of(), sliceStart);
        return HandleResult.STOPPED;
      }
      return HandleResult.after(result, failures);
    }

    addPausedNanos(run.id(), sliceStart);
    boolean waiting;
    try {
      Boolean paused = locks.withLock(AgentLocks.runKey(run.id()), () ->
          transactions.inTransaction(() -> {
            AgentRun latest = runs.findById(run.id()).orElse(null);
            if (latest == null || latest.status() != AgentRunStatus.RUNNING) {
              return false;
            }
            ToolCall pending = toolCalls.insert(new ToolCall(0, run.id(), toolName, arguments,
                ToolCallStatus.PENDING_APPROVAL, false, "", null, null, now, null, null));
            appendToolCallTrace(pending, argumentsSummary);
            OffsetDateTime expiresAt = now.plusMinutes(
                Math.max(1, properties.getApprovalTtlMinutes()));
            ToolApproval approval = approvals.insert(new ToolApproval(0, pending.id(),
                run.userId(), null, null, expiresAt, "", now));
            traces.append(run.id(), AgentTraceType.APPROVAL_REQUIRED, payload(
                "approvalId", approval.id(),
                "toolCallId", pending.id(),
                "toolName", toolName.wireName(),
                "summary", argumentsSummary,
                "expiresAt", expiresAt));
            AgentRun waitingRun = latest.withStatus(AgentRunStatus.WAITING_APPROVAL,
                OffsetDateTime.now(clock), null, null);
            if (!runs.updateIfStatus(waitingRun, AgentRunStatus.RUNNING)) {
              throw new PauseStateRaceException();
            }
            return true;
          }));
      waiting = Boolean.TRUE.equals(paused);
    } catch (PauseStateRaceException ex) {
      AgentRun latest = runs.findById(run.id()).orElse(null);
      if (latest == null || latest.status() != AgentRunStatus.RUNNING) {
        return HandleResult.STOPPED;
      }
      throw new BusinessException(ErrorCode.CONFLICT, "运行状态已变化，请重试");
    }
    if (!waiting) {
      return HandleResult.STOPPED;
    }
    // A fast subscriber may confirm and resume during after-commit. Only pause the worker when
    // the run is still actually waiting; otherwise a synchronous resume already owns the run.
    AgentRun afterPause = runs.findById(run.id()).orElse(null);
    return afterPause != null && afterPause.status() == AgentRunStatus.WAITING_APPROVAL
        ? HandleResult.PAUSED : HandleResult.STOPPED;
  }

  private void appendWhileRunning(long id, AgentTraceType type, Map<String, Object> data) {
    locks.withLock(AgentLocks.runKey(id), () -> {
      if (runs.findById(id).filter(r -> r.status() == AgentRunStatus.RUNNING).isPresent()) {
        traces.append(id, type, data);
      }
    });
  }

  private ToolCall executeReadOnly(AgentRun run, CurrentUser actor, ToolHandler handler,
                                   Map<String, Object> arguments, String argumentsSummary, long sliceStart) {
    OffsetDateTime now = OffsetDateTime.now(clock);
    ToolCall executing = locks.withLock(AgentLocks.runKey(run.id()), () -> {
      if (runs.findById(run.id()).filter(r -> r.status() == AgentRunStatus.RUNNING).isEmpty()) {
        throw new java.util.concurrent.CancellationException();
      }
      var started = toolCalls.insert(new ToolCall(0, run.id(), handler.name(), arguments,
          ToolCallStatus.EXECUTING, true, "", null, null, now, now, null));
      appendToolCallTrace(started, argumentsSummary);
      return started;
    });
    ToolCall finished;
    List<ToolReference> refs = List.of();
    try {
      Runnable checkpoint = () -> {
        if (cancelledRuns.contains(run.id()) || timeoutExceeded(run.id(), sliceStart)
            || runs.findById(run.id()).filter(r -> r.status() == AgentRunStatus.RUNNING).isEmpty()) {
          throw new java.util.concurrent.CancellationException();
        }
        AgentAccess.requireBusiness(currentUsers.requireActive(run.userId()));
      };
      ToolExecutionResult result = handler.execute(new ToolContext(actor, run.id(), executing.id(),
          null, checkpoint, progress -> appendWhileRunning(run.id(), AgentTraceType.STATUS,
              payload("status", "summarizing", "progress", progress))), arguments);
      if (result.success()) {
        refs = result.refs();
        Map<String, Object> stored = new LinkedHashMap<>();
        stored.put("data", result.data());
        stored.put("refs", refsToMaps(refs));
        finished = executing.withStatus(ToolCallStatus.SUCCEEDED, OffsetDateTime.now(clock),
            truncate(result.summary(), 1000), stored, null);
      } else {
        String error = result.errorMessage() == null ? "工具执行失败" : result.errorMessage();
        finished = executing.withStatus(ToolCallStatus.FAILED, OffsetDateTime.now(clock),
            truncate(error, 1000), result.data().isEmpty() ? null : Map.of("data", result.data()),
            truncate(error, 500));
      }
    } catch (BusinessException ex) {
      finished = executing.withStatus(ToolCallStatus.FAILED, OffsetDateTime.now(clock),
          truncate(ex.getMessage(), 1000), null, truncate(ex.getMessage(), 500));
    } catch (ToolValidationException | IllegalArgumentException ex) {
      finished = executing.withStatus(ToolCallStatus.FAILED, OffsetDateTime.now(clock),
          truncate(ex.getMessage(), 1000), null, truncate(ex.getMessage(), 500));
    } catch (RuntimeException ex) {
      finished = executing.withStatus(ToolCallStatus.FAILED, OffsetDateTime.now(clock),
          "工具执行失败", null, "工具执行失败");
    }
    if (handler.name() == ToolName.SUMMARIZE_CONVERSATION
        && finished.status() == ToolCallStatus.FAILED && finished.resultData() == null
        && !com.astra.agent.tool.SummarizeConversationTool.INACCESSIBLE_MESSAGES.equals(finished.errorMessage())) {
      String reason = "摘要读取已终止";
      var data = com.astra.agent.tool.SummarizeConversationTool.interrupted(
          arguments, executing.id(), traces.list(run.id()), reason);
      finished = executing.withStatus(ToolCallStatus.FAILED, OffsetDateTime.now(clock), reason, data, reason);
    }
    ToolCall terminal = finished;
    List<ToolReference> verified = refs;
    locks.withLock(AgentLocks.runKey(run.id()), () -> {
      if (toolCalls.updateIfStatus(terminal, ToolCallStatus.EXECUTING)) {
        appendToolResultTrace(terminal, verified);
      }
    });
    return finished;
  }

  private void finalizeSuccess(AgentRun run, String text, String requestId, long sliceStart,
                               List<AnswerFacts.Item> items) {
    locks.withLock(AgentLocks.runKey(run.id()), () -> transactions.inTransaction(() -> {
      if (runs.lock(run.id()).filter(r -> r.status() == AgentRunStatus.RUNNING).isEmpty()) return;
      CurrentUser actor = AgentAccess.requireBusiness(currentUsers.requireActive(run.userId()));
      var calls = toolCalls.findByRunId(run.id());
      promptBuilder.references(actor, run.contextRefs(), calls);
      var checked = items == null ? null : promptBuilder.answers.recheck(actor, promptBuilder.answers.scope(calls), items);
      if (checked != null && checked.lostAccess()) throw AnswerSelection.invalid();
      if (timeoutExceeded(run.id(), sliceStart)) {
        timeoutRun(run, sliceStart);
        return;
      }
      saveAnswer(run, actor, text, requestId, checked == null ? null : checked.items());
    }));
  }

  private void saveAnswer(AgentRun run, CurrentUser actor, String text, String requestId,
                          List<AnswerFacts.Item> items) {
    OffsetDateTime now = OffsetDateTime.now(clock);
    AgentMessage assistant = messages.insert(new AgentMessage(0, run.sessionId(),
        MessageRole.ASSISTANT, text == null ? "" : text, run.id(), List.of(), now));
    AgentRun succeeded = run.withOutputMessageId(assistant.id(), now)
        .withStatus(AgentRunStatus.SUCCEEDED, now, null, null);
    if (!runs.updateIfStatus(succeeded, AgentRunStatus.RUNNING)) {
      messages.deleteById(assistant.id());
      return;
    }
    traces.append(run.id(), AgentTraceType.TEXT,
        payload("text", text == null ? "" : text, "messageId", assistant.id()));
    traces.append(run.id(), AgentTraceType.RUN_FINISHED, payload(
        "status", AgentRunStatus.SUCCEEDED.name(), "messageId", assistant.id(), "answerItems", items));
    audit.append(actor, new AuditService.Entry(AuditAction.AGENT_RUN_FINISHED,
        AuditTarget.AGENT_RUN, run.id(), "session:" + run.sessionId(),
        "Agent 运行成功", AuditService.Result.SUCCESS, requestId));
  }

  private void timeoutRun(AgentRun run, long sliceStart) {
    OffsetDateTime now = OffsetDateTime.now(clock);
    AgentRun timedOut = run.withStatus(AgentRunStatus.TIMEOUT, now, "TIMEOUT", "运行超时");
    if (!runs.updateIfStatus(timedOut, AgentRunStatus.RUNNING)) {
      return;
    }
    traces.append(run.id(), AgentTraceType.ERROR, payload(
        "code", ErrorCode.INTERNAL_ERROR.name(), "message", "运行超时", "retryable", true));
    traces.append(run.id(), AgentTraceType.RUN_FINISHED,
        payload("status", AgentRunStatus.TIMEOUT.name()));
    audit.append(null, new AuditService.Entry(AuditAction.AGENT_RUN_FINISHED,
        AuditTarget.AGENT_RUN, run.id(), "session:" + run.sessionId(),
        "Agent 运行超时", AuditService.Result.FAILED, null));
  }

  private void failRun(AgentRun run, ErrorCode code, String message, boolean retryable,
                       String partialText, List<ToolReference> ignored, long sliceStart) {
    OffsetDateTime now = OffsetDateTime.now(clock);
    String safe = truncate(safeMessage(message, "运行失败"), 500);
    AgentMessage partial = null;
    if (partialText != null && !partialText.isBlank()) {
      partial = messages.insert(new AgentMessage(0, run.sessionId(), MessageRole.ASSISTANT,
          partialText, run.id(), List.of(), now));
    }
    AgentRun target = run;
    if (partial != null) {
      target = target.withOutputMessageId(partial.id(), now);
    }
    AgentRun failed = target.withStatus(AgentRunStatus.FAILED, now, code.name(), safe);
    if (!runs.updateIfStatus(failed, run.status())) {
      if (partial != null) {
        messages.deleteById(partial.id());
      }
      return;
    }
    if (partial != null) {
      traces.append(run.id(), AgentTraceType.TEXT,
          payload("text", partialText, "messageId", partial.id()));
    }
    traces.append(run.id(), AgentTraceType.ERROR, payload(
        "code", code.name(), "message", safe, "retryable", retryable));
    traces.append(run.id(), AgentTraceType.RUN_FINISHED,
        payload("status", AgentRunStatus.FAILED.name(), "errorCode", code.name()));
    audit.append(null, new AuditService.Entry(AuditAction.AGENT_RUN_FINISHED,
        AuditTarget.AGENT_RUN, run.id(), "session:" + run.sessionId(),
        "Agent 运行失败：" + safe, AuditService.Result.FAILED, null));
  }

  public void cleanupBudget(long runId) {
    pausedUsedNanos.remove(runId);
    longRuns.remove(runId);
    startedMillis.remove(runId);
  }

  private void addPausedNanos(long runId, long sliceStart) {
    long used = pausedUsedNanos.getOrDefault(runId, 0L);
    pausedUsedNanos.put(runId, used + elapsed(runId, sliceStart));
  }

  private long elapsed(long runId, long sliceStart) {
    long wall = clock.millis() - startedMillis.getOrDefault(runId, clock.millis());
    return Math.max(System.nanoTime() - sliceStart, wall * 1_000_000L);
  }

  private boolean timeoutExceeded(long runId, long sliceStart) {
    return remainingNanos(runId, sliceStart) <= 0;
  }

  private long remainingNanos(long runId, long sliceStart) {
    long seconds = longRuns.contains(runId) ? properties.getSummaryTimeoutSeconds()
        : Math.min(120, properties.getRunTimeoutSeconds());
    long limitNanos = Math.max(0, seconds) * 1_000_000_000L;
    long used = pausedUsedNanos.getOrDefault(runId, 0L);
    long slice = elapsed(runId, sliceStart);
    return limitNanos - used - slice;
  }

  private String validateArguments(AgentRun run, CurrentUser actor, ToolHandler handler,
                                   Map<String, Object> arguments) {
    try {
      ToolArgumentValidator.validate(handler.inputSchema(), arguments);
      promptBuilder.references(actor, run.contextRefs(), toolCalls.findByRunId(run.id()))
          .check(handler.name(), arguments);
      if (handler.name().readOnly()) handler.validate(actor, arguments);
      else com.astra.agent.tool.WriteArguments.check(handler, actor, arguments, true);
      return null;
    } catch (BusinessException ex) {
      return ex.getMessage();
    } catch (ToolValidationException | IllegalArgumentException ex) {
      return ex.getMessage();
    }
  }

  private Map<String, Object> parseArguments(String argumentsJson) {
    try {
      JsonNode node = json.readTree(argumentsJson == null || argumentsJson.isBlank()
          ? "{}" : argumentsJson);
      if (node == null || !node.isObject()) {
        return null;
      }
      @SuppressWarnings("unchecked")
      Map<String, Object> map = json.convertValue(node, LinkedHashMap.class);
      return map;
    } catch (Exception ex) {
      return null;
    }
  }

  private String safeArgumentSummary(ToolHandler handler, Map<String, Object> arguments) {
    try {
      String summary = handler.summarizeArguments(arguments);
      return summary == null ? "" : truncate(summary, 1000);
    } catch (RuntimeException ex) {
      return "";
    }
  }

  private void appendToolCallTrace(ToolCall call) {
    appendToolCallTrace(call, safeArgumentSummary(registry.handler(call.toolName()),
        call.arguments()));
  }

  private void appendToolCallTrace(ToolCall call, String argumentsSummary) {
    traces.append(call.runId(), AgentTraceType.TOOL_CALL, payload(
        "toolCallId", call.id(),
        "toolName", call.toolName().wireName(),
        "readOnly", call.readOnly(),
        "argumentsSummary", argumentsSummary == null ? "" : argumentsSummary));
  }

  private void appendToolResultTrace(ToolCall call, List<ToolReference> refs) {
    Map<String, Object> payload = payload(
        "toolCallId", call.id(),
        "toolName", call.toolName().wireName(),
        "status", call.status().name(),
        "resultSummary", call.resultSummary());
    List<Map<String, Object>> refMaps = refsToMaps(refs);
    if (call.toolName() == ToolName.SUMMARIZE_CONVERSATION && call.resultData() != null
        && call.resultData().get("data") instanceof Map<?, ?> data
        && data.get("coverage") instanceof Map<?, ?> coverage) {
      payload.put("coverage", coverage);
    }
    if (!refMaps.isEmpty()) {
      payload.put("refs", refMaps);
    }
    traces.append(call.runId(), AgentTraceType.TOOL_RESULT, payload);
  }

  static String callId(long toolCallId) {
    return "call_" + toolCallId;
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

  static Map<String, Object> payload(Object... pairs) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i + 1 < pairs.length; i += 2) {
      if (pairs[i + 1] != null) {
        map.put(String.valueOf(pairs[i]), pairs[i + 1]);
      }
    }
    return map;
  }

  static String truncate(String value, int max) {
    if (value == null) {
      return "";
    }
    return value.length() <= max ? value : value.substring(0, max);
  }

  private static String safeMessage(String value, String fallback) {
    return value == null || value.isBlank() ? fallback : value;
  }

  private static ErrorCode parseErrorCode(String raw) {
    if (raw != null) {
      try {
        return ErrorCode.valueOf(raw);
      } catch (IllegalArgumentException ignored) {
        // Fall through to safe generic code.
      }
    }
    return ErrorCode.LLM_UPSTREAM_ERROR;
  }

  private enum HandleResult {
    DONE, PAUSED, STOPPED, REPEATED_FAILURE;

    static HandleResult after(ToolCall call, ToolFailureStreak failures) {
      return failures.observe(call) ? REPEATED_FAILURE : DONE;
    }
  }

  private static final class PauseStateRaceException extends RuntimeException {
    private PauseStateRaceException() {
      super(null, null, false, false);
    }
  }

  private record StepResult(String text, List<LlmToolCall> toolCalls,
                            LlmStreamEvent.Failed failure, boolean cancelled,
                            boolean producedAny) {
    static StepResult failed(LlmStreamEvent.Failed failure) {
      return new StepResult("", List.of(), failure, false, false);
    }
  }

  private static final class ToolCallBuilder {
    private String id;
    private String name;
    private final StringBuilder arguments = new StringBuilder();

    void merge(LlmStreamEvent.ToolCallDelta delta) {
      if (delta.id() != null && !delta.id().isBlank()) {
        id = delta.id();
      }
      if (delta.name() != null && !delta.name().isBlank()) {
        name = delta.name();
      }
      arguments.append(delta.argumentsDelta());
    }

    LlmToolCall build(long runId, int syntheticIndex) {
      String finalId = id == null || id.isBlank()
          ? "call_" + runId + "_" + syntheticIndex : id;
      String finalName = name == null ? "" : name;
      String json = arguments.length() == 0 ? "{}" : arguments.toString();
      return new LlmToolCall(finalId, finalName.isBlank() ? "unknown" : finalName, json);
    }
  }
}
