package com.astra.agent;

import com.astra.agent.approval.AgentApprovalService;
import com.astra.agent.approval.ApprovalDecision;
import com.astra.agent.approval.ApprovedToolExecutor;
import com.astra.agent.approval.ToolApproval;
import com.astra.agent.approval.ToolApprovalMapper;
import com.astra.agent.approval.ToolApprovalRepository;
import com.astra.agent.approval.ToolApprovalRepositoryImpl;
import com.astra.agent.config.AgentProperties;
import com.astra.agent.run.AgentTraceEventMapper;
import com.astra.agent.run.AgentTraceEventRepositoryImpl;
import com.astra.agent.run.AgentTraceService;
import com.astra.agent.run.ToolCall;
import com.astra.agent.run.ToolCallMapper;
import com.astra.agent.run.ToolCallRepository;
import com.astra.agent.run.ToolCallRepositoryImpl;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.runtime.AgentEventBus;
import com.astra.agent.runtime.RunResumeTrigger;
import com.astra.agent.session.AgentMessage;
import com.astra.agent.session.AgentMessageMapper;
import com.astra.agent.session.AgentMessageRepository;
import com.astra.agent.session.AgentMessageRepositoryImpl;
import com.astra.agent.session.AgentRun;
import com.astra.agent.session.AgentRunMapper;
import com.astra.agent.session.AgentRunRepository;
import com.astra.agent.session.AgentRunRepositoryImpl;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.session.AgentSession;
import com.astra.agent.session.AgentSessionMapper;
import com.astra.agent.session.AgentSessionRepository;
import com.astra.agent.session.AgentSessionRepositoryImpl;
import com.astra.agent.session.MessageRole;
import com.astra.agent.support.AgentJson;
import com.astra.agent.support.AgentLocks;
import com.astra.agent.support.AgentTime;
import com.astra.agent.support.SpringAgentTransactions;
import com.astra.agent.tool.CreateQuestionTool;
import com.astra.agent.tool.ToolContext;
import com.astra.agent.tool.ToolExecutionResult;
import com.astra.agent.tool.ToolHandler;
import com.astra.agent.tool.ToolName;
import com.astra.agent.tool.ToolRegistry;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.UserDirectoryQuery;
import com.astra.workbench.api.QuestionCommandService;
import com.astra.workbench.api.WorkbenchQueryService;
import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.ibatis.annotations.Mapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.MountableFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real Spring transaction manager + MySQL 8 rollback evidence for approval decisions and write
 * tool execution. Workbench/Audit are test doubles that write to MySQL through Spring's shared
 * JdbcTemplate transaction connection, so a rolled-back business write must leave no row behind.
 */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
class ApprovalTransactionMysqlTest {
  private static final long USER_ID = 8L;
  private static final OffsetDateTime NOW =
      OffsetDateTime.parse("2026-12-28T10:00:00+08:00");
  private static final Clock FIXED_CLOCK =
      Clock.fixed(NOW.toInstant(), AgentTime.ZONE);

  private static MySQLContainer<?> mysql;
  private static String jdbcUrl;
  private static String username;
  private static String password;

  @BeforeAll
  static void startMysqlAndApplySchema() throws Exception {
    mysql = new MySQLContainer<>("mysql:8.0").withDatabaseName("astra");
    mysql.start();
    jdbcUrl = mysql.getJdbcUrl();
    username = mysql.getUsername();
    password = mysql.getPassword();
    Path schema = Path.of("..", "..", "database", "01_schema.sql").toAbsolutePath().normalize();
    assertThat(schema).exists();
    mysql.copyFileToContainer(MountableFile.forHostPath(schema), "/tmp/astra-schema.sql");
    var applied = mysql.execInContainer("sh", "-c",
        "MYSQL_PWD=\"$MYSQL_ROOT_PASSWORD\" mysql --default-character-set=utf8mb4 -uroot "
            + "< /tmp/astra-schema.sql");
    assertThat(applied.getExitCode()).as(applied.getStderr()).isZero();
    prepareApprovalFixture(jdbcUrl, username, password);
  }

  // Isolated Testcontainers fixture while the public Iter 3 snapshot is pending.
  static void prepareApprovalFixture(String url, String user, String pwd) throws Exception {
    try (var db = java.sql.DriverManager.getConnection(url, user, pwd);
         var statement = db.createStatement();
         var columns = statement.executeQuery(
             "SHOW COLUMNS FROM agent_tool_approval LIKE 'approved_arguments'")) {
      if (!columns.next()) {
        statement.execute("ALTER TABLE agent_tool_approval ADD approved_arguments JSON NULL");
      }
    }
  }

  @AfterAll
  static void stopMysql() {
    if (mysql != null) {
      mysql.stop();
    }
  }

  private ApplicationContextRunner runner() {
    return new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            TransactionAutoConfiguration.class,
            MybatisPlusAutoConfiguration.class))
        .withPropertyValues(
            "spring.datasource.url=" + jdbcUrl,
            "spring.datasource.username=" + username,
            "spring.datasource.password=" + password,
            "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver")
        .withUserConfiguration(TestBeans.class);
  }

  @Test
  void confirmWritesOnceInMysqlAndReplayDoesNotDuplicate() {
    runner().run(context -> {
      Fixture f = Fixture.prepare(context);
      var result = f.approvals.confirm(f.actor, f.approval.id(), "req_mysql_ok");
      assertThat(result.decision()).isEqualTo(ApprovalDecision.APPROVED);
      assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);

      assertThat(f.count("SELECT COUNT(*) FROM wb_question_thread")).isEqualTo(1);
      assertThat(f.toolStatus()).isEqualTo("SUCCEEDED");
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isEqualTo(1);
      assertThat(f.traceCount("approval_decided")).isEqualTo(1);
      assertThat(f.traceCount("tool_result")).isEqualTo(1);

      var replay = f.approvals.confirm(f.actor, f.approval.id(), "req_mysql_replay");
      assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.count("SELECT COUNT(*) FROM wb_question_thread")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isEqualTo(1);
      assertThat(f.traceCount("approval_decided")).isEqualTo(1);
      assertThat(f.traceCount("tool_result")).isEqualTo(1);
    });
  }

  @Test
  void successStateUpdateFailureRollsBackQuestionWriteAndSuccessAuditInMysql() {
    runner().run(context -> {
      Fixture f = Fixture.prepare(context);
      f.toolCalls.failUpdateTo = ToolCallStatus.SUCCEEDED;
      f.toolCalls.failUpdateRemaining.set(1);

      var result = f.approvals.confirm(f.actor, f.approval.id(), "req_mysql_success_fail");
      assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
      assertThat(f.count("SELECT COUNT(*) FROM wb_question_thread")).isZero();
      assertThat(f.toolStatus()).isEqualTo("FAILED");
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isEqualTo(1);
      assertThat(f.traceCount("tool_result")).isEqualTo(1);
    });
  }

  @Test
  void workbenchFailureRollsBackInsertedQuestionRowInMysql() {
    runner().run(context -> {
      Fixture f = Fixture.prepare(context);
      f.questions.failAfterInsertRemaining.set(1);

      var result = f.approvals.confirm(f.actor, f.approval.id(), "req_mysql_workbench_fail");
      assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
      assertThat(f.count("SELECT COUNT(*) FROM wb_question_thread")).isZero();
      assertThat(f.toolStatus()).isEqualTo("FAILED");
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isEqualTo(1);
    });
  }

  @Test
  void executionAuditFailureRollsBackQuestionWriteAndAuditRowInMysql() {
    runner().run(context -> {
      Fixture f = Fixture.prepare(context);
      f.audit.failAfterInsertToolExecutedSuccess.set(1);

      var result = f.approvals.confirm(f.actor, f.approval.id(), "req_mysql_audit_fail");
      assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
      assertThat(f.count("SELECT COUNT(*) FROM wb_question_thread")).isZero();
      assertThat(f.toolStatus()).isEqualTo("FAILED");
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isEqualTo(1);
    });
  }

  @Test
  void consecutiveToolExecutionAuditFailuresRollBackThenRetryPublishesTerminalResult() {
    runner().run(context -> {
      Fixture f = Fixture.prepare(context);
      f.audit.failToolExecutedRemaining.set(2);

      var first = f.approvals.confirm(f.actor, f.approval.id(), "req_mysql_double_audit");
      assertThat(first.toolStatus()).isEqualTo(ToolCallStatus.APPROVED);
      assertThat(f.count("SELECT COUNT(*) FROM wb_question_thread")).isZero();
      assertThat(f.toolStatus()).isEqualTo("APPROVED");
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isZero();
      assertThat(f.traceCount("tool_result")).isZero();

      var retried = f.approvals.confirm(f.actor, f.approval.id(), "req_mysql_double_retry");
      assertThat(retried.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.count("SELECT COUNT(*) FROM wb_question_thread")).isEqualTo(1);
      assertThat(f.toolStatus()).isEqualTo("SUCCEEDED");
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isZero();
      assertThat(f.traceCount("tool_result")).isEqualTo(1);
      String payload = f.jdbc.queryForObject(
          "SELECT CAST(payload AS CHAR) FROM agent_trace_event "
              + "WHERE run_id = ? AND trace_type = 'tool_result'",
          String.class, f.runId());
      assertThat(payload).contains("\"status\"").contains("SUCCEEDED");
    });
  }

  @Test
  void decisionAuditFailureRollsBackApprovalAndToolThenRetryExecutesOnce() {
    runner().run(context -> {
      Fixture f = Fixture.prepare(context);
      f.audit.failAfterInsertApproved.set(1);

      assertThatThrownBy(() ->
          f.approvals.confirm(f.actor, f.approval.id(), "req_mysql_decision_fail"))
          .isInstanceOf(IllegalStateException.class);
      assertThat(f.count("SELECT COUNT(*) FROM agent_tool_approval WHERE decision IS NOT NULL"))
          .isZero();
      assertThat(f.toolStatus()).isEqualTo("PENDING_APPROVAL");
      assertThat(f.count("SELECT COUNT(*) FROM wb_question_thread")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isZero();
      assertThat(f.count("SELECT COUNT(*) FROM agent_trace_event")).isZero();

      var retried = f.approvals.confirm(f.actor, f.approval.id(), "req_mysql_decision_retry");
      assertThat(retried.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.count("SELECT COUNT(*) FROM wb_question_thread")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isEqualTo(1);
    });
  }

  @Test
  void decisionToolUpdateFailureRollsBackApprovalDecisionInMysql() {
    runner().run(context -> {
      Fixture f = Fixture.prepare(context);
      f.toolCalls.failUpdateTo = ToolCallStatus.APPROVED;
      f.toolCalls.failUpdateRemaining.set(1);

      assertThatThrownBy(() ->
          f.approvals.confirm(f.actor, f.approval.id(), "req_mysql_tool_race"))
          .isInstanceOf(com.astra.common.error.BusinessException.class);
      assertThat(f.count("SELECT COUNT(*) FROM agent_tool_approval WHERE decision IS NOT NULL"))
          .isZero();
      assertThat(f.toolStatus()).isEqualTo("PENDING_APPROVAL");
      assertThat(f.count("SELECT COUNT(*) FROM wb_question_thread")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isZero();
      assertThat(f.count("SELECT COUNT(*) FROM agent_trace_event")).isZero();
    });
  }

  private static final class Fixture {
    final JdbcTemplate jdbc;
    final AgentApprovalService approvals;
    final CurrentUser actor;
    final ToolApproval approval;
    final SwitchableToolCallRepository toolCalls;
    final MutableAuditService audit;
    final MutableQuestionCommands questions;
    final Map<String, Object> ids;

    private Fixture(org.springframework.context.ApplicationContext context) {
      this.jdbc = new JdbcTemplate(context.getBean(javax.sql.DataSource.class));
      this.approvals = context.getBean(AgentApprovalService.class);
      this.toolCalls = (SwitchableToolCallRepository) context.getBean(ToolCallRepository.class);
      this.audit = (MutableAuditService) context.getBean(AuditService.class);
      this.questions = (MutableQuestionCommands) context.getBean(QuestionCommandService.class);
      this.actor = context.getBean(CurrentUserProvider.class).requireCurrent();
      clearData();
      jdbc.update("INSERT INTO iam_department (id, name) VALUES (1, '测试部')");
      jdbc.update("INSERT INTO iam_user (id, account, password_hash, name, department_id, role, "
          + "status) VALUES (?, 'u8', 'hash', '测试用户', 1, 'OPS', 'ACTIVE')", USER_ID);

      var sessions = context.getBean(AgentSessionRepository.class);
      var messages = context.getBean(AgentMessageRepository.class);
      var runs = context.getBean(AgentRunRepository.class);
      var approvalsRepo = context.getBean(ToolApprovalRepository.class);
      AgentSession session = sessions.insert(
          new AgentSession(0, USER_ID, "MySQL 测试", List.of(), NOW, NOW));
      AgentMessage message = messages.insert(new AgentMessage(0, session.id(), MessageRole.USER,
          "创建问题单", null, List.of(), NOW));
      AgentRun run = runs.insert(new AgentRun(0, session.id(), USER_ID, null,
          AgentRunStatus.WAITING_APPROVAL, message.id(), null, List.of(), 0, null, null,
          NOW, null, NOW, NOW));
      Map<String, Object> args = new LinkedHashMap<>();
      args.put("title", "MySQL 事务测试问题");
      args.put("questionText", "验证写入回滚");
      args.put("sourceMessageIds", List.of());
      ToolCall call = toolCalls.insert(new ToolCall(0, run.id(), ToolName.CREATE_QUESTION, args,
          ToolCallStatus.PENDING_APPROVAL, false, "", null, null, NOW, null, null));
      ToolApproval pending = approvalsRepo.insert(
          new ToolApproval(0, call.id(), USER_ID, null, null, NOW.plusMinutes(10), "", NOW));
      this.approval = pending;
      this.ids = Map.of("runId", run.id(), "toolCallId", call.id(), "approvalId", pending.id());
    }

    static Fixture prepare(org.springframework.context.ApplicationContext context) {
      return new Fixture(context);
    }

    long toolCallId() {
      return (Long) ids.get("toolCallId");
    }

    long runId() {
      return (Long) ids.get("runId");
    }

    String toolStatus() {
      return jdbc.queryForObject("SELECT call_status FROM agent_tool_call WHERE id = ?",
          String.class, toolCallId());
    }

    int count(String sql) {
      Integer value = jdbc.queryForObject(sql, Integer.class);
      return value == null ? 0 : value;
    }

    int auditCount(AuditAction action, String result) {
      Integer value = jdbc.queryForObject(
          "SELECT COUNT(*) FROM audit_log WHERE action_type = ? AND result = ?",
          Integer.class, action.name(), result);
      return value == null ? 0 : value;
    }

    int traceCount(String type) {
      Integer value = jdbc.queryForObject(
          "SELECT COUNT(*) FROM agent_trace_event WHERE run_id = ? AND trace_type = ?",
          Integer.class, runId(), type);
      return value == null ? 0 : value;
    }

    private void clearData() {
      for (String table : List.of("agent_trace_event", "agent_tool_approval", "agent_tool_call",
          "agent_run", "agent_message", "agent_session", "wb_question_thread", "audit_log",
          "iam_user", "iam_department")) {
        jdbc.execute("DELETE FROM " + table);
      }
    }
  }

  @Configuration
  @MapperScan(basePackages = "com.astra.agent", annotationClass = Mapper.class)
  static class TestBeans {
    @Bean
    ObjectMapper objectMapper() {
      return AgentJson.defaultMapper();
    }

    @Bean
    Clock fixedClock() {
      return FIXED_CLOCK;
    }

    @Bean
    AgentLocks agentLocks() {
      return new AgentLocks();
    }

    @Bean
    AgentEventBus eventBus() {
      return new AgentEventBus();
    }

    @Bean
    AgentTraceEventRepositoryImpl traceEvents(AgentTraceEventMapper mapper, ObjectMapper json) {
      return new AgentTraceEventRepositoryImpl(mapper, json);
    }

    @Bean
    SpringAgentTransactions transactions(PlatformTransactionManager manager) {
      return new SpringAgentTransactions(manager);
    }

    @Bean
    ToolCallRepository toolCallRepository(ToolCallMapper mapper, ObjectMapper json) {
      return new SwitchableToolCallRepository(new ToolCallRepositoryImpl(mapper, json));
    }

    @Bean
    ToolApprovalRepository approvalRepository(ToolApprovalMapper mapper) {
      return new ToolApprovalRepositoryImpl(mapper, AgentJson.defaultMapper());
    }

    @Bean
    AgentRunRepository runRepository(AgentRunMapper mapper, ObjectMapper json) {
      return new AgentRunRepositoryImpl(mapper, json);
    }

    @Bean
    AgentSessionRepository sessionRepository(AgentSessionMapper mapper, ObjectMapper json) {
      return new AgentSessionRepositoryImpl(mapper, json);
    }

    @Bean
    AgentMessageRepository messageRepository(AgentMessageMapper mapper, ObjectMapper json) {
      return new AgentMessageRepositoryImpl(mapper, json);
    }

    @Bean
    CurrentUserProvider currentUserProvider() {
      CurrentUser user = new CurrentUser(USER_ID, CurrentUser.Role.OPS, "u8", "测试用户", 1,
          CurrentUser.AccountStatus.ACTIVE);
      return new CurrentUserProvider() {
        @Override
        public CurrentUser requireCurrent() {
          return user;
        }

        @Override
        public CurrentUser requireActive(long userId) {
          if (userId != USER_ID) {
            throw new IllegalArgumentException("unknown user");
          }
          return user;
        }
      };
    }

    @Bean
    AuditService auditService(JdbcTemplate jdbc) {
      return new MutableAuditService(jdbc);
    }

    @Bean
    JdbcTemplate jdbcTemplate(javax.sql.DataSource dataSource) {
      return new JdbcTemplate(dataSource);
    }

    @Bean
    WorkbenchQueryService workbenchQueryService() {
      return new WorkbenchQueryService() {
        @Override
        public Event analyzeEvent(CurrentUser actor, long eventId) {
          throw new UnsupportedOperationException();
        }

        @Override
        public Question requireQuestion(CurrentUser actor, long questionId) {
          throw new UnsupportedOperationException();
        }
      };
    }

    @Bean
    QuestionCommandService questionCommandService(JdbcTemplate jdbc) {
      return new MutableQuestionCommands(jdbc);
    }

    @Bean
    MessageQuery messageQuery() {
      return new MessageQuery() {
        @Override
        public Map<Long, Message> findVisible(CurrentUser actor, java.util.Set<Long> messageIds) {
          return Map.of();
        }

        @Override
        public List<Message> visibleMessages(CurrentUser actor, long conversationId,
                                             java.util.Set<Long> messageIds,
                                             OffsetDateTime from, OffsetDateTime to, int limit) {
          return List.of();
        }
      };
    }

    @Bean
    UserDirectoryQuery userDirectoryQuery() {
      return new UserDirectoryQuery() {
        @Override
        public Map<Long, User> findUsers(CurrentUser actor, java.util.Set<Long> userIds) {
          return Map.of();
        }

        @Override
        public User requireActiveBusinessUser(CurrentUser actor, long userId) {
          throw new UnsupportedOperationException();
        }
      };
    }

    @Bean
    ToolRegistry toolRegistry(WorkbenchQueryService workbench, QuestionCommandService questions,
                              MessageQuery messages, UserDirectoryQuery users) {
      List<ToolHandler> handlers = new ArrayList<>();
      handlers.add(new CreateQuestionTool(workbench, questions, messages, users));
      handlers.add(new StubHandler(ToolName.ANALYZE_EVENT));
      handlers.add(new StubHandler(ToolName.SUMMARIZE_CONVERSATION));
      handlers.add(new StubHandler(ToolName.DRAFT_REPLY));
      handlers.add(new StubHandler(ToolName.CREATE_TASK));
      handlers.add(new StubHandler(ToolName.QUERY_WORKBENCH));
      return new ToolRegistry(handlers);
    }

    @Bean
    AgentTraceService traceService(AgentTraceEventRepositoryImpl traceEvents,
                                   AgentEventBus eventBus, AgentLocks locks, Clock clock) {
      return new AgentTraceService(traceEvents, eventBus, locks, clock);
    }

    @Bean
    ApprovedToolExecutor approvedToolExecutor(ToolCallRepository calls, AgentRunRepository runs,
                                              ToolRegistry registry, AgentTraceService traces,
                                              AuditService audit, CurrentUserProvider users,
                                              AgentLocks locks, SpringAgentTransactions
                                                  transactions, Clock clock, ToolApprovalRepository approvals) {
      return new ApprovedToolExecutor(calls, runs, registry, traces, audit, users, locks,
          transactions, clock, approvals, org.mockito.Mockito.mock(com.astra.agent.skill.SkillRepository.class));
    }

    @Bean
    AgentApprovalService approvalService(ToolApprovalRepository approvals,
                                         ToolCallRepository calls, AgentRunRepository runs,
                                         AgentTraceService traces,
                                         AuditService audit, ApprovedToolExecutor executor,
                                         CurrentUserProvider users,
                                         RunResumeTrigger resumeTrigger, AgentLocks locks,
                                         SpringAgentTransactions transactions, Clock clock) {
      return new AgentApprovalService(approvals, calls, runs, traces, audit, executor,
          users, resumeTrigger, locks, transactions, new AgentProperties(), clock);
    }

    @Bean
    RunResumeTrigger resumeTrigger() {
      return (runId, requestId) -> { };
    }
  }

  static final class StubHandler implements ToolHandler {
    private final ToolName name;

    StubHandler(ToolName name) {
      this.name = name;
    }

    @Override
    public ToolName name() {
      return name;
    }

    @Override
    public String description() {
      return name.wireName();
    }

    @Override
    public Map<String, Object> inputSchema() {
      return Map.of("type", "object", "properties", Map.of());
    }

    @Override
    public void validate(CurrentUser actor, Map<String, Object> arguments) {
    }

    @Override
    public ToolExecutionResult execute(ToolContext context, Map<String, Object> arguments) {
      return ToolExecutionResult.ok("ok", Map.of(), List.of());
    }

    @Override
    public String summarizeArguments(Map<String, Object> arguments) {
      return "";
    }
  }

  static final class SwitchableToolCallRepository implements ToolCallRepository {
    private final ToolCallRepository delegate;
    volatile ToolCallStatus failUpdateTo;
    final AtomicInteger failUpdateRemaining = new AtomicInteger();

    SwitchableToolCallRepository(ToolCallRepository delegate) {
      this.delegate = delegate;
    }

    @Override
    public ToolCall insert(ToolCall call) {
      return delegate.insert(call);
    }

    @Override
    public java.util.Optional<ToolCall> findById(long id) {
      return delegate.findById(id);
    }

    @Override
    public List<ToolCall> findByRunId(long runId) {
      return delegate.findByRunId(runId);
    }

    @Override
    public boolean updateIfStatus(ToolCall call, ToolCallStatus expected) {
      ToolCallStatus target = failUpdateTo;
      if (target != null && call.status() == target && failUpdateRemaining.get() > 0
          && failUpdateRemaining.getAndDecrement() > 0) {
        return false;
      }
      return delegate.updateIfStatus(call, expected);
    }

    @Override
    public void deleteByRunId(long runId) {
      delegate.deleteByRunId(runId);
    }
  }

  static final class MutableAuditService implements AuditService {
    private final JdbcTemplate jdbc;
    final AtomicInteger failAfterInsertApproved = new AtomicInteger();
    final AtomicInteger failAfterInsertToolExecutedSuccess = new AtomicInteger();
    final AtomicInteger failToolExecutedRemaining = new AtomicInteger();

    MutableAuditService(JdbcTemplate jdbc) {
      this.jdbc = jdbc;
    }

    @Override
    public void append(CurrentUser actor, Entry entry) {
      jdbc.update("INSERT INTO audit_log (actor_id, action_type, target_type, target_id, "
              + "target_code, summary, result, request_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
          actor == null ? null : actor.userId(), entry.actionType().name(),
          entry.targetType() == null ? null : entry.targetType().name(), entry.targetId(),
          entry.targetCode() == null ? "" : entry.targetCode(),
          entry.summary() == null ? "" : entry.summary(), entry.result().name(),
          entry.requestId());
      if (entry.actionType() == AuditAction.AGENT_TOOL_APPROVED
          && failAfterInsertApproved.get() > 0 && failAfterInsertApproved.getAndDecrement() > 0) {
        throw new IllegalStateException("audit unavailable");
      }
      if (entry.actionType() == AuditAction.AGENT_TOOL_EXECUTED
          && entry.result() == Result.SUCCESS
          && failAfterInsertToolExecutedSuccess.get() > 0
          && failAfterInsertToolExecutedSuccess.getAndDecrement() > 0) {
        throw new IllegalStateException("audit unavailable");
      }
      if (entry.actionType() == AuditAction.AGENT_TOOL_EXECUTED
          && failToolExecutedRemaining.get() > 0
          && failToolExecutedRemaining.getAndDecrement() > 0) {
        throw new IllegalStateException("audit unavailable");
      }
    }
  }

  static final class MutableQuestionCommands implements QuestionCommandService {
    private final JdbcTemplate jdbc;
    final AtomicInteger failAfterInsertRemaining = new AtomicInteger();

    MutableQuestionCommands(JdbcTemplate jdbc) {
      this.jdbc = jdbc;
    }

    @Override
    public WorkbenchQueryService.Question create(CurrentUser actor, Create command) {
      KeyHolder keys = new GeneratedKeyHolder();
      jdbc.update(connection -> {
        PreparedStatement ps = connection.prepareStatement(
            "INSERT INTO wb_question_thread (code, event_id, title, question_text, asked_by, "
                + "asked_at, status) VALUES (?, ?, ?, ?, ?, NOW(3), 'UNCLAIMED')",
            Statement.RETURN_GENERATED_KEYS);
        ps.setString(1, "Q-MYSQL-" + System.nanoTime());
        if (command.eventId() == null) {
          ps.setNull(2, java.sql.Types.BIGINT);
        } else {
          ps.setLong(2, command.eventId());
        }
        ps.setString(3, command.title());
        ps.setString(4, command.questionText());
        ps.setLong(5, actor.userId());
        return ps;
      }, keys);
      long id = keys.getKey() == null ? 0 : keys.getKey().longValue();
      if (failAfterInsertRemaining.get() > 0
          && failAfterInsertRemaining.getAndDecrement() > 0) {
        throw new IllegalStateException("workbench write failed");
      }
      return new WorkbenchQueryService.Question(id, "Q-MYSQL-" + id, command.title(),
          command.questionText(), command.eventId(), command.assigneeId(), "UNCLAIMED",
          command.sourceMessageIds());
    }
  }
}
