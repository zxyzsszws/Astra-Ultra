package com.astra.agent;

import com.astra.agent.approval.AgentApprovalService;
import com.astra.agent.approval.ApprovalDecision;
import com.astra.agent.approval.ApprovedToolExecutor;
import com.astra.agent.approval.ToolApproval;
import com.astra.agent.approval.ToolApprovalRepository;
import com.astra.agent.config.AgentProperties;
import com.astra.agent.model.ModelConfig;
import com.astra.agent.model.ModelConfigCipher;
import com.astra.agent.model.ModelConfigRepository;
import com.astra.agent.model.ModelConfigService;
import com.astra.agent.run.AgentTraceEvent;
import com.astra.agent.run.AgentTraceEventRepository;
import com.astra.agent.run.AgentTraceService;
import com.astra.agent.run.AgentTraceType;
import com.astra.agent.run.ToolCall;
import com.astra.agent.run.ToolCallRepository;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.runtime.AgentChatService;
import com.astra.agent.runtime.AgentEventBus;
import com.astra.agent.runtime.AgentRuntime;
import com.astra.agent.runtime.LlmClient;
import com.astra.agent.runtime.LlmConnection;
import com.astra.agent.runtime.LlmRequest;
import com.astra.agent.runtime.LlmStreamEvent;
import com.astra.agent.runtime.PromptBuilder;
import com.astra.agent.session.AgentContextRef;
import com.astra.agent.session.AgentMessage;
import com.astra.agent.session.AgentMessageRepository;
import com.astra.agent.session.AgentRun;
import com.astra.agent.session.AgentRunRepository;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.session.AgentSession;
import com.astra.agent.session.AgentSessionRepository;
import com.astra.agent.session.MessageRole;
import com.astra.agent.skill.Skill;
import com.astra.agent.skill.SkillAdminService;
import com.astra.agent.skill.SkillRepository;
import com.astra.agent.support.AgentJson;
import com.astra.agent.support.AgentLocks;
import com.astra.agent.support.AgentTransactions;
import com.astra.agent.tool.AnalyzeEventTool;
import com.astra.agent.tool.CreateQuestionTool;
import com.astra.agent.tool.CreateTaskTool;
import com.astra.agent.tool.DraftReplyTool;
import com.astra.agent.tool.SummarizeConversationTool;
import com.astra.agent.tool.ToolRegistry;
import com.astra.agent.view.AgentViews;
import com.astra.agent.web.AgentAdminController;
import com.astra.agent.web.AgentController;
import com.astra.agent.web.AgentSseService;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.api.MessageCommand;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.UserDirectoryQuery;
import com.astra.workbench.api.QuestionCommandService;
import com.astra.workbench.api.TaskCommandService;
import com.astra.workbench.api.WorkbenchQueryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Deterministic test harness: in-memory repositories, scripted Stub LLM, fake clock and Core /
 * Workbench test doubles derived from the public API contracts. No network, database or real key.
 */
public final class AgentTestHarness {
  public static final long USER_MAIN = 8L;
  public static final long USER_OUTSIDER = 9L;
  public static final long USER_FRONTLINE = 5L;
  public static final long USER_MANAGER = 7L;
  public static final long USER_ADMIN = 21L;
  public static final long CONVERSATION_ID = 4L;
  public static final long OUTSIDER_CONVERSATION_ID = 5L;
  public static final long EVENT_ID = 2L;
  public static final long QUESTION_ID = 20L;
  public static final String API_KEY = "sk-test-1234567890abcd";
  public static final String SECRET = "test-only-llm-key-secret";

  public final ObjectMapper json = AgentJson.defaultMapper();
  public final MutableClock clock = new MutableClock(
      OffsetDateTime.parse("2026-12-28T10:00:00+08:00").toInstant(), AgentTimeZone.ZONE);
  public final AgentProperties properties = new AgentProperties();
  public final FakeCore core = new FakeCore(clock);
  public final FakeWorkbench workbench = new FakeWorkbench();
  public final ScriptedLlmClient llm = new ScriptedLlmClient();

  public final InMemorySessions sessions = new InMemorySessions();
  public final InMemoryMessages messages = new InMemoryMessages();
  public final InMemoryRuns runs = new InMemoryRuns();
  public final InMemoryTraceEvents traceEvents = new InMemoryTraceEvents();
  public final InMemoryToolCalls toolCalls = new InMemoryToolCalls();
  public final InMemoryApprovals approvals = new InMemoryApprovals();
  public final InMemorySkills skills = new InMemorySkills();
  public final InMemoryModelConfig modelConfigs = new InMemoryModelConfig();

  public final AgentLocks locks = new AgentLocks();
  public final HarnessTransactions transactions = new HarnessTransactions();
  public final AgentEventBus eventBus = new AgentEventBus();
  public final AgentTraceService traces;
  public final ModelConfigCipher cipher;
  public final ModelConfigService modelConfigService;
  public final PromptBuilder promptBuilder;
  public final ToolRegistry registry;
  public final SkillAdminService skillService;
  public final AgentRuntime runtime;
  public final ApprovedToolExecutor approvedToolExecutor;
  public final AgentApprovalService approvalService;
  public final AgentChatService chatService;
  public final AgentSseService sseService;
  public final AgentController controller;
  public final AgentAdminController adminController;
  public final Executor executor;

  public AgentTestHarness() {
    this(Runnable::run);
  }

  public AgentTestHarness(Executor executor) {
    this.executor = executor;
    this.traces = new AgentTraceService(traceEvents, eventBus, locks, clock);
    this.cipher = new ModelConfigCipher(SECRET);
    this.modelConfigService = new ModelConfigService(modelConfigs, cipher, llm, core, core, clock);
    OffsetDateTime now = OffsetDateTime.now(clock);
    modelConfigs.save(new ModelConfig(0, "https://api.example.test/v1", "stub-model",
        cipher.encrypt(API_KEY), 0.3, 2048, 55, USER_ADMIN, now, now));
    this.registry = new ToolRegistry(List.of(
        new com.astra.agent.tool.QueryWorkbenchTool(workbench, properties),
        new AnalyzeEventTool(workbench),
        new SummarizeConversationTool(core, core, clock, llm, modelConfigService, json, properties),
        new DraftReplyTool(workbench, core, core),
        new CreateQuestionTool(workbench, workbench, core, core),
        new CreateTaskTool(workbench, workbench, core, core)));
    this.promptBuilder = new PromptBuilder(workbench, core, core, core, json);
    this.skillService = new SkillAdminService(skills, core, core, clock);
    this.runtime = new AgentRuntime(runs, sessions, messages, toolCalls, approvals, skills, traces,
        promptBuilder, registry, llm, modelConfigService, core, core, properties, locks,
        transactions, clock, json, executor);
    this.approvedToolExecutor = new ApprovedToolExecutor(toolCalls, runs, registry, traces, core,
        core, locks, transactions, clock, approvals, skills);
    this.approvalService = new AgentApprovalService(approvals, toolCalls, runs, traces, core,
        approvedToolExecutor, core, runtime, locks, transactions, properties, clock);
    this.chatService = new AgentChatService(sessions, messages, runs, traceEvents, toolCalls,
        approvals, promptBuilder, registry, skillService, runtime, traces, core, locks,
        transactions, clock, core);
    this.sseService = new AgentSseService(eventBus, traces, runs, json, 15000L);
    this.controller = new AgentController(core, chatService, approvalService, sseService);
    this.adminController = new AgentAdminController(core, skillService, modelConfigService);
  }

  public CurrentUser admin() {
    return core.users.get(USER_ADMIN);
  }

  public AgentViews.Session newSession(String title, List<AgentContextRef> refs) {
    return chatService.createSession(core.requireCurrent(), title, refs, "req_test_session");
  }

  public AgentViews.Session newSession() {
    return newSession("测试会话", List.of());
  }

  public AgentViews.RunCreated startRun(long sessionId, String content) {
    return chatService.createRun(core.requireCurrent(), sessionId, content, null, null,
        "req_test_run");
  }

  public AgentViews.RunCreated startWithEvidence(long id, String text) {
    return startRun(id, text, List.of(
        new AgentContextRef(com.astra.agent.session.AgentContextRefType.EVENT, 2),
        new AgentContextRef(com.astra.agent.session.AgentContextRefType.MESSAGE, 803),
        new AgentContextRef(com.astra.agent.session.AgentContextRefType.MESSAGE, 804)), null);
  }

  public AgentViews.RunCreated startRun(long sessionId, String content,
                                        List<AgentContextRef> refs, Long skillId) {
    return chatService.createRun(core.requireCurrent(), sessionId, content, refs, skillId,
        "req_test_run");
  }

  public AgentViews.RunDetail runDetail(long runId) {
    return chatService.getRunDetail(core.requireCurrent(), runId);
  }

  public AgentRun run(long runId) {
    return runs.findById(runId).orElseThrow();
  }

  public List<AgentTraceEvent> events(long runId) {
    return traceEvents.findByRunId(runId);
  }

  public List<String> traceTypes(long runId) {
    return events(runId).stream().map(e -> e.type().wireName()).toList();
  }

  public List<AuditRecord> audits(AuditAction action) {
    return core.audits.stream().filter(a -> a.entry().actionType() == action).toList();
  }

  public static final class AgentTimeZone {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
  }

  public static final class MutableClock extends Clock {
    private Instant instant;
    private final ZoneId zone;

    MutableClock(Instant instant, ZoneId zone) {
      this.instant = instant;
      this.zone = zone;
    }

    public void advance(Duration duration) {
      instant = instant.plus(duration);
    }

    public void advanceMinutes(long minutes) {
      advance(Duration.ofMinutes(minutes));
    }

    @Override
    public ZoneId getZone() {
      return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return new MutableClock(instant, zone);
    }

    @Override
    public Instant instant() {
      return instant;
    }
  }

  public record AuditRecord(Long actorId, AuditService.Entry entry) {}

  public static CurrentUser businessUser(long id, String account, String name) {
    return new CurrentUser(id, CurrentUser.Role.OPS, account, name, 2,
        CurrentUser.AccountStatus.ACTIVE);
  }

  public static final class FakeCore implements CurrentUserProvider, UserDirectoryQuery,
      ConversationQuery, MessageQuery, MessageCommand, AuditService {
    public CurrentUser currentUser;
    public final Map<Long, CurrentUser> users = new LinkedHashMap<>();
    public final Map<Long, String> names = new HashMap<>();
    public final Map<Long, String> departments = new HashMap<>();
    public final Map<Long, String> conversationCodes = new HashMap<>();
    public final Map<Long, String> conversationNames = new HashMap<>();
    public final Map<Long, Set<Long>> conversationMembers = new HashMap<>();
    public final Map<Long, Message> messages = new LinkedHashMap<>();
    public final List<AuditRecord> audits = new ArrayList<>();
    public int sendCount;
    public int failAuditRemaining;
    public AuditAction failAuditAction;
    private final Clock clock;

    FakeCore(Clock clock) {
      this.clock = clock;
      putUser(USER_MAIN, CurrentUser.Role.OPS, "U008", "王运维", 2);
      putUser(USER_OUTSIDER, CurrentUser.Role.OPS, "U009", "李外组", 3);
      putUser(USER_FRONTLINE, CurrentUser.Role.FRONTLINE, "U005", "张一线", 1);
      putUser(USER_MANAGER, CurrentUser.Role.MANAGER, "U007", "陈主管", 1);
      putUser(USER_ADMIN, CurrentUser.Role.ADMIN, "SA01", "系统管理员", 1);
      departments.put(1L, "综合部");
      departments.put(2L, "运维部");
      departments.put(3L, "外部协作");
      conversationCodes.put(CONVERSATION_ID, "G-004");
      conversationNames.put(CONVERSATION_ID, "运维一组");
      conversationMembers.put(CONVERSATION_ID, Set.of(USER_MAIN, USER_FRONTLINE, USER_MANAGER));
      conversationCodes.put(OUTSIDER_CONVERSATION_ID, "G-005");
      conversationNames.put(OUTSIDER_CONVERSATION_ID, "其他组");
      conversationMembers.put(OUTSIDER_CONVERSATION_ID, Set.of(USER_OUTSIDER));
      OffsetDateTime base = OffsetDateTime.parse("2026-12-27T09:00:00+08:00");
      putMessage(803, CONVERSATION_ID, USER_FRONTLINE, "机房温度过高，已电话通知空调厂家。",
          base.plusHours(1));
      putMessage(804, CONVERSATION_ID, USER_MAIN, "厂家反馈压缩机需更换，预计明天到场。",
          base.plusHours(2));
      putMessage(900, OUTSIDER_CONVERSATION_ID, USER_OUTSIDER, "其他组内部消息，不应泄露。",
          base.plusHours(3));
      currentUser = users.get(USER_MAIN);
    }

    private void putUser(long id, CurrentUser.Role role, String account, String name, long dept) {
      CurrentUser user = new CurrentUser(id, role, account, name, dept,
          CurrentUser.AccountStatus.ACTIVE);
      users.put(id, user);
      names.put(id, name);
    }

    void putMessage(long id, long conversationId, long senderId, String content,
                            OffsetDateTime sentAt) {
      messages.put(id, new Message(id, "M-" + id, conversationId, senderId, names.get(senderId),
          content, sentAt, null, Set.of()));
    }

    public void setStatus(long userId, CurrentUser.AccountStatus status) {
      CurrentUser old = users.get(userId);
      users.put(userId, new CurrentUser(old.userId(), old.role(), old.account(), old.name(),
          old.departmentId(), status));
      if (currentUser != null && currentUser.userId() == userId) {
        currentUser = users.get(userId);
      }
    }

    public void setRole(long userId, CurrentUser.Role role) {
      CurrentUser old = users.get(userId);
      users.put(userId, new CurrentUser(old.userId(), role, old.account(), old.name(),
          old.departmentId(), old.status()));
      if (currentUser != null && currentUser.userId() == userId) {
        currentUser = users.get(userId);
      }
    }

    public void switchTo(long userId) {
      currentUser = users.get(userId);
    }

    @Override
    public CurrentUser requireCurrent() {
      if (currentUser == null) {
        throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录");
      }
      return currentUser;
    }

    @Override
    public CurrentUser requireActive(long userId) {
      CurrentUser user = users.get(userId);
      if (user == null) {
        throw new BusinessException(ErrorCode.NOT_FOUND, "账号不存在");
      }
      return user;
    }

    @Override
    public Map<Long, User> findUsers(CurrentUser actor, Set<Long> userIds) {
      Map<Long, User> result = new LinkedHashMap<>();
      for (Long id : userIds) {
        CurrentUser user = users.get(id);
        if (user != null) {
          result.put(id, new User(user.userId(), user.name(), user.departmentId(),
              departments.getOrDefault(user.departmentId(), ""), user.role(), user.status()));
        }
      }
      return result;
    }

    @Override
    public User requireActiveBusinessUser(CurrentUser actor, long userId) {
      CurrentUser user = users.get(userId);
      if (user == null) {
        throw new BusinessException(ErrorCode.NOT_FOUND, "账号不存在");
      }
      if (user.status() != CurrentUser.AccountStatus.ACTIVE
          || user.role() == CurrentUser.Role.ADMIN) {
        throw new BusinessException(ErrorCode.FORBIDDEN, "账号不可作为业务处理人");
      }
      return findUsers(actor, Set.of(userId)).get(userId);
    }

    private boolean readable(CurrentUser actor, long conversationId) {
      return actor != null && conversationMembers.getOrDefault(conversationId, Set.of())
          .contains(actor.userId());
    }

    private Conversation conversation(long conversationId) {
      if (!conversationCodes.containsKey(conversationId)) {
        throw new BusinessException(ErrorCode.NOT_FOUND, "会话不存在");
      }
      return new Conversation(conversationId, conversationCodes.get(conversationId),
          conversationNames.get(conversationId));
    }

    @Override
    public Set<Long> visibleConversationIds(CurrentUser actor) {
      Set<Long> result = new LinkedHashSet<>();
      if (actor == null) {
        return result;
      }
      for (Map.Entry<Long, Set<Long>> entry : conversationMembers.entrySet()) {
        if (entry.getValue().contains(actor.userId())) {
          result.add(entry.getKey());
        }
      }
      return result;
    }

    @Override
    public Conversation requireReadable(CurrentUser actor, long conversationId) {
      Conversation value = conversation(conversationId);
      if (!readable(actor, conversationId)) {
        throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该会话");
      }
      return value;
    }

    @Override
    public Conversation requireWritable(CurrentUser actor, long conversationId) {
      return requireReadable(actor, conversationId);
    }

    @Override
    public Map<Long, Message> findVisible(CurrentUser actor, Set<Long> messageIds) {
      Map<Long, Message> result = new LinkedHashMap<>();
      for (Long id : messageIds) {
        Message message = messages.get(id);
        if (message != null && readable(actor, message.conversationId())) {
          result.put(id, message);
        }
      }
      return result;
    }

    @Override
    public List<Message> visibleMessages(CurrentUser actor, long conversationId,
                                         Set<Long> messageIds, OffsetDateTime from,
                                         OffsetDateTime to, int limit) {
      requireReadable(actor, conversationId);
      List<Message> filtered = messages.values().stream()
          .filter(m -> m.conversationId() == conversationId)
          .filter(m -> messageIds == null || messageIds.isEmpty()
              || messageIds.contains(m.id()))
          .filter(m -> from == null || !m.sentAt().isBefore(from))
          .filter(m -> to == null || m.sentAt().isBefore(to))
          .sorted(Comparator.comparingLong(Message::id))
          .toList();
      if (limit > 0 && filtered.size() > limit) {
        filtered = filtered.subList(filtered.size() - limit, filtered.size());
      }
      return List.copyOf(filtered);
    }

    private List<Message> snapshot;
    public int pages;
    public Runnable afterPage = () -> {};

    @Override
    public MessageQuery.Page visiblePage(CurrentUser actor, long conversationId,
        OffsetDateTime from, OffsetDateTime to, String cursor, int limit) {
      requireReadable(actor, conversationId);
      if (cursor == null) {
        snapshot = visibleMessages(actor, conversationId, Set.of(), from, to, 0).stream()
            .sorted(Comparator.comparing(Message::sentAt).thenComparingLong(Message::id).reversed())
            .toList();
      }
      int start = cursor == null ? 0 : Integer.parseInt(cursor);
      int end = Math.min(snapshot.size(), start + limit);
      pages++;
      afterPage.run();
      return new MessageQuery.Page(snapshot.subList(start, end),
          end == snapshot.size() ? null : String.valueOf(end), end < snapshot.size());
    }

    @Override
    public MessageCommand.Result send(CurrentUser actor, MessageCommand.Send command) {
      sendCount++;
      long id = 1000 + sendCount;
      Message created = new Message(id, "M-" + id, command.conversationId(), actor.userId(),
          actor.name(), command.content(), OffsetDateTime.now(clock), command.replyToMessageId(),
          command.mentionedUserIds());
      messages.put(id, created);
      return new MessageCommand.Result(created, false);
    }

    @Override
    public void append(CurrentUser actor, Entry entry) {
      if (failAuditRemaining > 0
          && (failAuditAction == null || failAuditAction == entry.actionType())) {
        failAuditRemaining--;
        throw new IllegalStateException("audit service unavailable");
      }
      audits.add(new AuditRecord(actor == null ? null : actor.userId(), entry));
    }
  }

  public record TaskCreateRecord(long actorId, TaskCommandService.Create command) {}

  public record QuestionCreateRecord(long actorId, QuestionCommandService.Create command) {}

  public static final class FakeWorkbench implements WorkbenchQueryService,
      QuestionCommandService, TaskCommandService {
    public final Map<Long, Event> events = new LinkedHashMap<>();
    public final Map<Long, Question> questions = new LinkedHashMap<>();
    public final List<QuestionCreateRecord> questionCreates = new ArrayList<>();
    public final List<TaskCreateRecord> taskCreates = new ArrayList<>();
    public int questionSeq = 100;
    public int taskSeq = 200;
    public int failAfterQuestionCreate;

    FakeWorkbench() {
      Question q = new Question(QUESTION_ID, "Q-101", "空调故障处理", "压缩机是否在保修期内？",
          EVENT_ID, USER_MAIN, "OPEN", List.of(803L));
      questions.put(q.id(), q);
      Task t = new Task(10, "T-010", "联系厂家确认保修", USER_MAIN, "OPEN", "", List.of(803L));
      events.put(EVENT_ID, new Event(EVENT_ID, "YS-1102", "机房温度告警",
          "已定位空调故障", "更换压缩机", List.of(q), List.of(t), List.of(803L, 804L)));
    }

    public final List<List<Long>> overviewBatches = new ArrayList<>();
    public int analyses;
    public Long eventTotal;

    @Override
    public Page queryWorkbench(CurrentUser actor, Criteria criteria) {
      if ("EVENT".equals(criteria.type()) && eventTotal != null) {
        var items = events.values().stream().skip((long) (criteria.page() - 1) * criteria.pageSize())
            .limit(criteria.pageSize()).map(e -> new Fact("EVENT", e.id(), e.code(), null,
                e.title(), "跟进中")).toList();
        return new Page(items, criteria.page(), criteria.pageSize(), eventTotal,
            new Counts(events.size(), 0, events.size(), 2));
      }
      var event = events.get(EVENT_ID);
      var task = event.tasks().get(0);
      var fact = new Fact("TASK", task.id(), task.code(), event.id(), task.text(), task.status());
      return new Page(List.of(fact), criteria.page(), criteria.pageSize(), 1, new Counts(1, 0, 1, 1));
    }

    @Override
    public List<EventOverview> eventOverviews(CurrentUser actor, List<Long> ids) {
      overviewBatches.add(List.copyOf(ids));
      return ids.stream().filter(events::containsKey).map(events::get)
          .map(e -> new EventOverview(e.id(), e.code(), e.title(), "", "", e.progressSummary(),
              e.nextStep(), null, e.questions().size(), 0, e.tasks().size(), 0, List.of())).toList();
    }

    @Override
    public Event analyzeEvent(CurrentUser actor, long eventId) {
      analyses++;
      if (actor == null || actor.role() == CurrentUser.Role.ADMIN) {
        throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问事件");
      }
      Event event = events.get(eventId);
      if (event == null) {
        throw new BusinessException(ErrorCode.NOT_FOUND, "事件不存在或不可见");
      }
      return event;
    }

    @Override
    public Question requireQuestion(CurrentUser actor, long questionId) {
      if (actor == null || actor.role() == CurrentUser.Role.ADMIN) {
        throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问问题");
      }
      Question question = questions.get(questionId);
      if (question == null) {
        throw new BusinessException(ErrorCode.NOT_FOUND, "问题不存在或不可见");
      }
      return question;
    }

    private Event eventWith(long eventId, List<Question> qs, List<Task> ts) {
      Event event = events.get(eventId);
      return new Event(event.id(), event.code(), event.title(), event.progressSummary(),
          event.nextStep(), List.copyOf(qs), List.copyOf(ts), event.evidenceMessageIds());
    }

    @Override
    public Question create(CurrentUser actor, QuestionCommandService.Create command) {
      if (actor == null || actor.role() == CurrentUser.Role.ADMIN) {
        throw new BusinessException(ErrorCode.FORBIDDEN, "无权创建问题");
      }
      if (command.eventId() != null) {
        analyzeEvent(actor, command.eventId());
      }
      questionCreates.add(new QuestionCreateRecord(actor.userId(), command));
      long id = ++questionSeq;
      Question created = new Question(id, "Q-" + id, command.title(), command.questionText(),
          command.eventId(), command.assigneeId(), "OPEN", command.sourceMessageIds());
      questions.put(id, created);
      if (command.eventId() != null && events.containsKey(command.eventId())) {
        Event event = events.get(command.eventId());
        List<Question> updated = new ArrayList<>(event.questions());
        updated.add(created);
        events.put(event.id(), eventWith(event.id(), updated, event.tasks()));
      }
      if (failAfterQuestionCreate > 0) {
        failAfterQuestionCreate--;
        throw new IllegalStateException("workbench write failed");
      }
      return created;
    }

    @Override
    public Task create(CurrentUser actor, TaskCommandService.Create command) {
      if (actor == null || actor.role() == CurrentUser.Role.ADMIN) {
        throw new BusinessException(ErrorCode.FORBIDDEN, "无权创建任务");
      }
      analyzeEvent(actor, command.eventId());
      taskCreates.add(new TaskCreateRecord(actor.userId(), command));
      long id = ++taskSeq;
      Task created = new Task(id, "T-" + id, command.text(), command.ownerId(), "OPEN",
          command.dueText(), command.sourceMessageIds());
      if (events.containsKey(command.eventId())) {
        Event event = events.get(command.eventId());
        List<Task> updated = new ArrayList<>(event.tasks());
        updated.add(created);
        events.put(event.id(), eventWith(event.id(), event.questions(), updated));
      }
      return created;
    }
  }

  public static final class ScriptedLlmClient implements LlmClient {
    private final Deque<Step> steps = new ArrayDeque<>();
    public java.util.function.Consumer<LlmRequest> onRequest = request -> {};
    public final List<LlmRequest> requests = new ArrayList<>();
    public final List<LlmConnection> connections = new ArrayList<>();

    public void enqueueText(String... chunks) {
      List<LlmStreamEvent> events = new ArrayList<>();
      for (String chunk : chunks) {
        events.add(new LlmStreamEvent.TextDelta(chunk));
      }
      events.add(new LlmStreamEvent.Completed("stop"));
      steps.add(new Step(events, null));
    }

    public void enqueueToolCall(String id, String name, String argumentsJson) {
      steps.add(new Step(toolCallEvents(List.of(new ToolCall(id, name, argumentsJson))), null));
    }

    public void enqueueToolCalls(ToolCall... calls) {
      steps.add(new Step(toolCallEvents(List.of(calls)), null));
    }

    public void enqueueFailure(String code, String message, boolean retryable) {
      steps.add(new Step(List.of(new LlmStreamEvent.Failed(code, message, retryable)), null));
    }

    public void enqueueEvents(LlmStreamEvent... events) {
      steps.add(new Step(List.of(events), null));
    }

    public void enqueueException(RuntimeException failure) {
      steps.add(new Step(List.of(), failure));
    }

    private static List<LlmStreamEvent> toolCallEvents(List<ToolCall> calls) {
      List<LlmStreamEvent> events = new ArrayList<>();
      int index = 0;
      for (ToolCall call : calls) {
        String args = call.argumentsJson();
        int mid = args.length() / 2;
        events.add(new LlmStreamEvent.ToolCallDelta(index, call.id(), call.name(),
            args.substring(0, mid)));
        events.add(new LlmStreamEvent.ToolCallDelta(index, null, null, args.substring(mid)));
        index++;
      }
      events.add(new LlmStreamEvent.Completed("tool_calls"));
      return events;
    }

    public int callCount() {
      return requests.size();
    }

    @Override
    public LlmStream stream(LlmConnection connection, LlmRequest request) {
      requests.add(request);
      onRequest.accept(request);
      connections.add(connection);
      Step selected = steps.isEmpty()
          ? new Step(List.of(new LlmStreamEvent.Completed("stop")), null) : steps.poll();
      Iterator<LlmStreamEvent> iterator = selected.events().iterator();
      return new LlmStream() {
        @Override
        public LlmStreamEvent nextEvent() {
          if (selected.failure() != null) {
            throw selected.failure();
          }
          return iterator.hasNext() ? iterator.next() : null;
        }

        @Override
        public void close() {
          // no-op
        }
      };
    }

    public record ToolCall(String id, String name, String argumentsJson) {}

    private record Step(List<LlmStreamEvent> events, RuntimeException failure) {}
  }

  /**
   * Test transaction manager: snapshots all mutable harness state and restores it on failure,
   * mirroring database rollback for repository, audit and cross-module write doubles.
   */
  public final class HarnessTransactions implements AgentTransactions {
    @Override
    public <T> T inTransaction(Supplier<T> action) {
      boolean outermost = !TransactionSynchronizationManager.isSynchronizationActive();
      if (outermost) {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
      }
      Snapshot snapshot = snapshot();
      T result;
      try {
        result = action.get();
      } catch (RuntimeException | Error ex) {
        if (outermost) {
          TransactionSynchronizationManager.clearSynchronization();
          TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        restore(snapshot);
        throw ex;
      }
      if (outermost) {
        List<TransactionSynchronization> synchronizations =
            new ArrayList<>(TransactionSynchronizationManager.getSynchronizations());
        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(false);
        for (TransactionSynchronization synchronization : synchronizations) {
          synchronization.afterCommit();
          synchronization.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
        }
      }
      return result;
    }

    private Snapshot snapshot() {
      Map<Long, List<AgentTraceEvent>> traceCopy = new LinkedHashMap<>();
      traceEvents.data.forEach((runId, list) -> traceCopy.put(runId, new ArrayList<>(list)));
      return new Snapshot(
          new LinkedHashMap<>(sessions.data), sessions.seq,
          new LinkedHashMap<>(messages.data), messages.seq,
          new LinkedHashMap<>(runs.data), runs.seq,
          traceCopy,
          new LinkedHashMap<>(toolCalls.data), toolCalls.seq,
          new LinkedHashMap<>(approvals.data), approvals.seq,
          new LinkedHashMap<>(skills.data), skills.seq,
          modelConfigs.stored,
          new ArrayList<>(core.audits),
          new LinkedHashMap<>(workbench.questions),
          new LinkedHashMap<>(workbench.events),
          new ArrayList<>(workbench.questionCreates),
          new ArrayList<>(workbench.taskCreates),
          workbench.questionSeq,
          workbench.taskSeq);
    }

    private void restore(Snapshot s) {
      replace(s.sessions, sessions.data);
      sessions.seq = s.sessionSeq;
      replace(s.messages, messages.data);
      messages.seq = s.messageSeq;
      replace(s.runs, runs.data);
      runs.seq = s.runSeq;
      traceEvents.data.clear();
      s.traceEvents.forEach((runId, list) ->
          traceEvents.data.put(runId, new ArrayList<>(list)));
      replace(s.toolCalls, toolCalls.data);
      toolCalls.seq = s.toolCallSeq;
      replace(s.approvals, approvals.data);
      approvals.seq = s.approvalSeq;
      replace(s.skills, skills.data);
      skills.seq = s.skillSeq;
      modelConfigs.stored = s.modelConfigStored;
      core.audits.clear();
      core.audits.addAll(s.audits);
      replace(s.questions, workbench.questions);
      replace(s.events, workbench.events);
      workbench.questionCreates.clear();
      workbench.questionCreates.addAll(s.questionCreates);
      workbench.taskCreates.clear();
      workbench.taskCreates.addAll(s.taskCreates);
      workbench.questionSeq = s.workbenchQuestionSeq;
      workbench.taskSeq = s.workbenchTaskSeq;
    }

    private <K, V> void replace(Map<K, V> source, Map<K, V> target) {
      target.clear();
      target.putAll(source);
    }
  }

  private record Snapshot(
      Map<Long, AgentSession> sessions, long sessionSeq,
      Map<Long, AgentMessage> messages, long messageSeq,
      Map<Long, AgentRun> runs, long runSeq,
      Map<Long, List<AgentTraceEvent>> traceEvents,
      Map<Long, ToolCall> toolCalls, long toolCallSeq,
      Map<Long, ToolApproval> approvals, long approvalSeq,
      Map<Long, Skill> skills, long skillSeq,
      ModelConfig modelConfigStored,
      List<AuditRecord> audits,
      Map<Long, WorkbenchQueryService.Question> questions,
      Map<Long, WorkbenchQueryService.Event> events,
      List<QuestionCreateRecord> questionCreates,
      List<TaskCreateRecord> taskCreates,
      int workbenchQuestionSeq,
      int workbenchTaskSeq) {}

  // ---- In-memory repositories -------------------------------------------------------------

  public final class InMemorySessions implements AgentSessionRepository {
    public void lockUserSessions(long userId) {}
    private long seq;
    private final Map<Long, AgentSession> data = new LinkedHashMap<>();

    @Override
    public AgentSession insert(AgentSession session) {
      long id = ++seq;
      AgentSession saved = new AgentSession(id, session.userId(), session.title(),
          session.contextRefs(), session.createdAt(), session.updatedAt());
      data.put(id, saved);
      return saved;
    }

    @Override
    public void update(AgentSession session) {
      if (!data.containsKey(session.id())) {
        throw new IllegalStateException("missing session " + session.id());
      }
      data.put(session.id(), session);
    }

    @Override
    public Optional<AgentSession> findById(long id) {
      return Optional.ofNullable(data.get(id));
    }

    @Override
    public List<AgentSession> findByUserId(long userId, int offset, int limit) {
      return data.values().stream().filter(s -> s.userId() == userId)
          .sorted(Comparator.comparing(AgentSession::updatedAt).reversed()
              .thenComparing(Comparator.comparingLong(AgentSession::id).reversed()))
          .skip(offset).limit(limit).toList();
    }

    @Override
    public long countByUserId(long userId) {
      return data.values().stream().filter(s -> s.userId() == userId).count();
    }

    @Override
    public void deleteById(long id) {
      data.remove(id);
    }
  }

  public final class InMemoryMessages implements AgentMessageRepository {
    private long seq;
    private final Map<Long, AgentMessage> data = new LinkedHashMap<>();

    @Override
    public AgentMessage insert(AgentMessage message) {
      long id = ++seq;
      AgentMessage saved = new AgentMessage(id, message.sessionId(), message.role(),
          message.content(), null, message.contextRefs(), message.createdAt());
      data.put(id, saved);
      return saved;
    }

    @Override
    public Optional<AgentMessage> findById(long id) {
      return Optional.ofNullable(data.get(id));
    }

    @Override
    public List<AgentMessage> findRecent(long sessionId, Long beforeMessageId, int limit) {
      return data.values().stream().filter(m -> m.sessionId() == sessionId)
          .filter(m -> beforeMessageId == null || m.id() < beforeMessageId)
          .sorted(Comparator.comparingLong(AgentMessage::id).reversed())
          .limit(limit).toList();
    }

    @Override
    public List<AgentMessage> findBySessionId(long sessionId) {
      return data.values().stream().filter(m -> m.sessionId() == sessionId)
          .sorted(Comparator.comparingLong(AgentMessage::id)).toList();
    }

    @Override
    public void deleteById(long id) {
      data.remove(id);
    }

    @Override
    public void deleteBySessionId(long sessionId) {
      data.values().removeIf(m -> m.sessionId() == sessionId);
    }
  }

  public final class InMemoryRuns implements AgentRunRepository {
    public Optional<AgentRun> lock(long id) { return findById(id); }

    public List<AgentRun> activeRuns() {
      return data.values().stream().filter(r -> r.status().active()).toList();
    }

    public Optional<AgentRun> active(long userId, boolean forUpdate) {
      return activeRuns().stream().filter(r -> r.userId() == userId).findFirst();
    }
    private long seq;
    private final Map<Long, AgentRun> data = new LinkedHashMap<>();

    @Override
    public AgentRun insert(AgentRun run) {
      long id = ++seq;
      AgentRun saved = new AgentRun(id, run.sessionId(), run.userId(), run.skillId(),
          run.status(), run.inputMessageId(), run.outputMessageId(), run.contextRefs(),
          run.stepCount(), run.errorCode(), run.errorMessage(), run.startedAt(), run.endedAt(),
          run.createdAt(), run.updatedAt());
      data.put(id, saved);
      return saved;
    }

    @Override
    public boolean updateIfStatus(AgentRun run, AgentRunStatus expectedStatus) {
      AgentRun existing = data.get(run.id());
      if (existing == null || existing.status() != expectedStatus) {
        return false;
      }
      data.put(run.id(), run);
      return true;
    }

    @Override
    public Optional<AgentRun> findById(long id) {
      return Optional.ofNullable(data.get(id));
    }

    @Override
    public Optional<AgentRun> findActiveBySessionId(long sessionId) {
      return data.values().stream().filter(r -> r.sessionId() == sessionId)
          .filter(r -> r.status().active())
          .max(Comparator.comparingLong(AgentRun::id));
    }

    @Override
    public List<AgentRun> findBySessionId(long sessionId) {
      return data.values().stream().filter(r -> r.sessionId() == sessionId)
          .sorted(Comparator.comparingLong(AgentRun::id)).toList();
    }

    @Override
    public void deleteById(long id) {
      data.remove(id);
    }

    @Override
    public void deleteBySessionId(long sessionId) {
      data.values().removeIf(r -> r.sessionId() == sessionId);
    }
  }

  public final class InMemoryTraceEvents implements AgentTraceEventRepository {
    private final Map<Long, List<AgentTraceEvent>> data = new LinkedHashMap<>();

    @Override
    public AgentTraceEvent insert(AgentTraceEvent event) {
      data.computeIfAbsent(event.runId(), k -> new ArrayList<>()).add(event);
      return event;
    }

    @Override
    public int maxSeq(long runId) {
      return data.getOrDefault(runId, List.of()).stream().mapToInt(AgentTraceEvent::seq)
          .max().orElse(0);
    }

    @Override
    public List<AgentTraceEvent> findByRunId(long runId) {
      return data.getOrDefault(runId, List.of()).stream()
          .sorted(Comparator.comparingInt(AgentTraceEvent::seq)).toList();
    }

    @Override
    public List<AgentTraceEvent> findByRunIdAfterSeq(long runId, int afterSeq) {
      return findByRunId(runId).stream().filter(e -> e.seq() > afterSeq).toList();
    }

    @Override
    public void deleteByRunId(long runId) {
      data.remove(runId);
    }

    public boolean containsSeq(long runId, int seq) {
      return data.getOrDefault(runId, List.of()).stream().anyMatch(e -> e.seq() == seq);
    }
  }

  public final class InMemoryToolCalls implements ToolCallRepository {
    private long seq;
    private final Map<Long, ToolCall> data = new LinkedHashMap<>();
    public ToolCallStatus failUpdateTo;
    public int failUpdateRemaining;
    public boolean failUpdateThrows;

    @Override
    public ToolCall insert(ToolCall call) {
      long id = ++seq;
      ToolCall saved = new ToolCall(id, call.runId(), call.toolName(), call.arguments(),
          call.status(), call.readOnly(), call.resultSummary(), call.resultData(),
          call.errorMessage(), call.createdAt(), call.startedAt(), call.endedAt());
      data.put(id, saved);
      return saved;
    }

    @Override
    public Optional<ToolCall> findById(long id) {
      return Optional.ofNullable(data.get(id));
    }

    @Override
    public List<ToolCall> findByRunId(long runId) {
      return data.values().stream().filter(c -> c.runId() == runId)
          .sorted(Comparator.comparingLong(ToolCall::id)).toList();
    }

    @Override
    public boolean updateIfStatus(ToolCall call, ToolCallStatus expected) {
      if (failUpdateRemaining > 0 && failUpdateTo == call.status()) {
        failUpdateRemaining--;
        if (failUpdateThrows) {
          throw new IllegalStateException("tool call update failed");
        }
        return false;
      }
      ToolCall existing = data.get(call.id());
      if (existing == null || existing.status() != expected) {
        return false;
      }
      data.put(call.id(), call);
      return true;
    }

    @Override
    public void deleteByRunId(long runId) {
      data.values().removeIf(c -> c.runId() == runId);
    }
  }

  public final class InMemoryApprovals implements ToolApprovalRepository {
    private long seq;
    private final Map<Long, ToolApproval> data = new LinkedHashMap<>();
    public int failDecideRemaining;

    @Override
    public ToolApproval insert(ToolApproval approval) {
      long id = ++seq;
      ToolApproval saved = new ToolApproval(id, approval.toolCallId(), approval.userId(),
          approval.decision(), approval.decidedAt(), approval.expiresAt(), approval.note(),
          approval.createdAt());
      data.put(id, saved);
      return saved;
    }

    @Override
    public Optional<ToolApproval> findById(long id) {
      return Optional.ofNullable(data.get(id));
    }

    @Override
    public Optional<ToolApproval> findByToolCallId(long toolCallId) {
      return data.values().stream().filter(a -> a.toolCallId() == toolCallId).findFirst();
    }

    @Override
    public Optional<ToolApproval> lock(long id) { return findById(id); }

    public boolean decideIfPending(long id, ApprovalDecision decision, OffsetDateTime decidedAt,
                                   String note, Map<String, Object> args) {
      if (failDecideRemaining > 0) {
        failDecideRemaining--;
        return false;
      }
      ToolApproval existing = data.get(id);
      if (existing == null || !existing.pending()) {
        return false;
      }
      data.put(id, existing.decided(decision, decidedAt, note, args));
      return true;
    }

    @Override
    public List<ToolApproval> findPendingExpired(OffsetDateTime now) {
      return data.values().stream().filter(ToolApproval::pending)
          .filter(a -> !a.expiresAt().isAfter(now))
          .sorted(Comparator.comparingLong(ToolApproval::id)).toList();
    }

    @Override
    public void deleteByRunId(long runId) {
      Set<Long> callIds = new LinkedHashSet<>();
      for (ToolCall call : toolCalls.data.values()) {
        if (call.runId() == runId) {
          callIds.add(call.id());
        }
      }
      data.values().removeIf(a -> callIds.contains(a.toolCallId()));
    }
  }

  public final class InMemorySkills implements SkillRepository {
    private long seq;
    private final Map<Long, Skill> data = new LinkedHashMap<>();

    @Override
    public Skill insert(Skill skill) {
      long id = ++seq;
      Skill saved = skill.withId(id);
      data.put(id, saved);
      return saved;
    }

    @Override
    public void update(Skill skill) {
      data.put(skill.id(), skill);
    }

    @Override
    public Optional<Skill> findById(long id) {
      return Optional.ofNullable(data.get(id));
    }

    @Override
    public Optional<Skill> findByName(String name) {
      return data.values().stream().filter(s -> s.name().equals(name)).findFirst();
    }

    @Override
    public List<Skill> findAll() {
      return data.values().stream().sorted(Comparator.comparingLong(Skill::id)).toList();
    }
  }

  public final class InMemoryModelConfig implements ModelConfigRepository {
    private ModelConfig stored;

    public void clear() {
      stored = null;
    }

    @Override
    public Optional<ModelConfig> findDefault() {
      return Optional.ofNullable(stored);
    }

    @Override
    public ModelConfig save(ModelConfig config) {
      ModelConfig saved = config.id() > 0 ? config : config.withId(1L);
      stored = saved;
      return saved;
    }
  }
}
