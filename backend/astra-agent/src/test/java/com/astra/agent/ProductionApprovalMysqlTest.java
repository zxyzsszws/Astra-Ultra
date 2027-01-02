package com.astra.agent;

import com.astra.agent.approval.AgentApprovalService;
import com.astra.agent.approval.ApprovalDecision;
import com.astra.agent.approval.ToolApprovalRepository;
import com.astra.agent.approval.ToolApprovalRepositoryImpl;
import com.astra.agent.config.AgentProperties;
import com.astra.agent.model.ModelConfigService;
import com.astra.agent.run.AgentTraceEventRepository;
import com.astra.agent.run.AgentTraceEventRepositoryImpl;
import com.astra.agent.run.AgentTraceService;
import com.astra.agent.run.ToolCall;
import com.astra.agent.run.ToolCallRepository;
import com.astra.agent.run.ToolCallRepositoryImpl;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.session.AgentContextRef;
import com.astra.agent.session.AgentContextRefType;
import com.astra.agent.runtime.AgentChatService;
import com.astra.agent.runtime.AgentEventBus;
import com.astra.agent.runtime.AgentRuntime;
import com.astra.agent.runtime.LlmClient;
import com.astra.agent.runtime.LlmConnection;
import com.astra.agent.runtime.LlmRequest;
import com.astra.agent.runtime.LlmStreamEvent;
import com.astra.agent.runtime.OpenAiLlmClient;
import com.astra.agent.session.AgentMessageRepository;
import com.astra.agent.session.AgentMessageRepositoryImpl;
import com.astra.agent.session.AgentRunRepository;
import com.astra.agent.session.AgentRunRepositoryImpl;
import com.astra.agent.session.AgentSessionRepository;
import com.astra.agent.session.AgentSessionRepositoryImpl;
import com.astra.agent.skill.SkillRepositoryImpl;
import com.astra.agent.support.AgentJson;
import com.astra.agent.support.AgentLocks;
import com.astra.agent.support.AgentTime;
import com.astra.agent.support.SpringAgentTransactions;
import com.astra.agent.view.AgentViews;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.UserDirectoryQuery;
import com.astra.core.audit.service.AuditServiceImpl;
import com.astra.core.chat.service.ChatMembershipService;
import com.astra.core.chat.service.ConversationQueryImpl;
import com.astra.core.chat.service.MessageAssembler;
import com.astra.core.chat.service.MessageQueryImpl;
import com.astra.core.identity.service.CurrentUserServiceImpl;
import com.astra.core.identity.service.DirectoryService;
import com.astra.core.identity.service.IdentityAccessService;
import com.astra.core.identity.service.UserViewAssembler;
import com.astra.workbench.api.QuestionCommandService;
import com.astra.workbench.api.TaskCommandService;
import com.astra.workbench.api.WorkbenchQueryService;
import com.astra.workbench.question.QuestionCommandServiceImpl;
import com.astra.workbench.query.WorkbenchQueryServiceImpl;
import com.astra.workbench.query.WorkbenchReadModel;
import com.astra.workbench.store.MyBatisWorkbenchStore;
import com.astra.workbench.task.TaskCommandServiceImpl;
import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.ibatis.annotations.Mapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.MountableFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Production-chain approval integration on real MySQL: production Core identity/audit/query beans,
 * production Workbench query/question/task beans, production Agent services, Spring transactions,
 * and a deterministic Stub LLM. No production test doubles are registered.
 */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
class ProductionApprovalMysqlTest {
  private static final long USER_MAIN = 8L;
  private static final long USER_OUTSIDER = 9L;
  private static final long USER_OTHER = 11L;
  private static final long USER_DISABLED = 19L;
  private static final long USER_MANAGER = 20L;
  private static final long USER_ADMIN = 21L;
  private static final long EVENT_ID = 2L;
  private static final long MESSAGE_ID = 803L;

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
    AgentMysqlSchema.migrate(mysql);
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
            "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
            "astra.jwt.secret=" + java.util.UUID.randomUUID(),
            "astra.llm.key-secret=test-only-llm-key-secret",
            "astra.agent.approval-ttl-minutes=10",
            "astra.agent.run-timeout-seconds=120")
        .withUserConfiguration(ProductionBeans.class);
  }

  @Test
  void twoWindowsAndCompetingEditsCommitOnlyTheWinningVersion() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      var actor = f.actor(USER_MAIN);
      var a = f.chatService.createSession(actor, "a", List.of(), "a");
      var b = f.chatService.createSession(actor, "b", List.of(), "b");
      var barrier = new java.util.concurrent.CyclicBarrier(2);
      var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
      try {
        f.llm.enqueueToolCall("proposal", "create_task", "{\"text\":\"原稿\"}");
        f.llm.enqueueText("另一个用户的回答");
        f.llm.enqueueText("已创建");
        var starts = List.of(a, b).stream().map(s -> pool.submit(() -> {
          barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
          try {
            f.chatService.createRun(actor, s.id(), "任务", List.of(), null, "run");
            return "created";
          } catch (BusinessException ex) {
            return ex.code().name();
          }
        })).toList();
        assertThat(List.of(starts.get(0).get(), starts.get(1).get()))
            .containsExactlyInAnyOrder("created", "AGENT_RUN_ACTIVE");
        long run = f.chatService.active(actor).id();
        long approval = f.approvalId(run);
        assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM agent_message", Integer.class)).isOne();
        var other = f.actor(USER_OTHER);
        assertThat(f.chatService.active(other)).isNull();
        var otherSession = f.chatService.createSession(other, "other", List.of(), "other");
        long otherRun = f.chatService.createRun(other, otherSession.id(), "问候", null, null, "other").runId();
        assertThat(f.runStatus(otherRun)).isEqualTo("SUCCEEDED");
        assertThat(f.chatService.active(actor).id()).isEqualTo(run);
        var service = context.getBean(com.astra.agent.approval.AgentApprovalService.class);
        var confirmations = List.of("编辑甲", "编辑乙").stream().map(text -> pool.submit(() -> {
          barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
          try {
            return service.confirm(actor, approval, Map.of("eventId", 2, "text", text,
                "ownerId", 11, "sourceMessageIds", List.of(803)), "edit").toolStatus().name();
          } catch (BusinessException ex) {
            return ex.code().name();
          }
        })).toList();
        assertThat(List.of(confirmations.get(0).get(), confirmations.get(1).get()))
            .containsExactlyInAnyOrder("SUCCEEDED", "CONFLICT");
        assertThat(f.jdbc.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(`arguments`, '$.text')) "
            + "FROM agent_tool_call", String.class)).isEqualTo("原稿");
        String winner = f.jdbc.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(approved_arguments, '$.text')) "
            + "FROM agent_tool_approval", String.class);
        assertThat(winner).isIn("编辑甲", "编辑乙");
        assertThat(f.jdbc.queryForObject("SELECT task_text FROM wb_task", String.class)).isEqualTo(winner);
        assertThat(f.auditCount(AuditAction.TASK_CREATED, "SUCCESS")).isOne();
        assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isOne();
        assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isOne();
        assertThat(f.jdbc.queryForList("SELECT summary FROM audit_log", String.class).toString())
            .contains("sourceMessageIds", "ownerId").doesNotContain("原稿", "编辑甲", "编辑乙");
        assertThat(f.chatService.getRunDetail(actor, run).traceEvents().toString())
            .doesNotContain("原稿", "编辑甲", "编辑乙");
        assertThat(f.traceCount(run, "approval_decided")).isOne();
        assertThat(f.traceCount(run, "tool_result")).isOne();
        assertThat(f.chatService.active(actor)).isNull();
      } finally {
        pool.shutdownNow();
      }
    });
  }

  @Test
  void repeatedFailurePersistsOneTerminalPairAndHistoryReason() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      f.llm.enqueueToolCall("guess1", "summarize_conversation",
          "{\"conversationId\":4,\"messageIds\":[900]}");
      f.llm.enqueueToolCall("guess2", "summarize_conversation",
          "{\"conversationId\":4,\"messageIds\":[9202,9203]}");
      long id = f.startRun("summarize_conversation",
          "{\"conversationId\":4,\"messageIds\":[9204]}");
      assertThat(f.llm.requestCount()).isEqualTo(3);
      assertThat(f.runStatus(id)).isEqualTo("FAILED");
      assertThat(f.traceCount(id, "tool_result")).isEqualTo(3);
      assertThat(f.traceCount(id, "error")).isEqualTo(1);
      assertThat(f.traceCount(id, "run_finished")).isEqualTo(1);
      var run = f.chatService.getRunDetail(f.actor(USER_MAIN), id).run();
      assertThat(run.errorMessage()).isEqualTo("工具重复失败，已停止执行");
      assertThat(f.tracePayload(id, "error", "message")).isEqualTo(run.errorMessage());
      assertThat(f.tracePayload(id, "run_finished", "errorCode")).isEqualTo(run.errorCode());
      assertThat(f.tracePayload(id, "run_finished", "status")).isEqualTo("FAILED");
      assertThat(f.auditCount(AuditAction.AGENT_RUN_FINISHED, "FAILED")).isEqualTo(1);
    });
  }

  @Test
  void answerSelectionCommitsWithMessageBeforePublishingAndRechecksStoredLinks() {
    runner().withPropertyValues("astra.agent.answer-items-enabled=true").run(context -> {
      Fixture f = new Fixture(context);
      var actor = f.actor(USER_MAIN);
      var session = f.chatService.createSession(actor, "核对进展", List.of(), "session");
      var mapper = context.getBean(ObjectMapper.class);
      var published = new ArrayList<Integer>();
      f.llm.enqueueToolCall("query", "query_workbench", "{\"type\":\"EVENT\",\"filter\":\"all\"}");
      f.llm.enqueueText("{\"items\":[{\"eventRef\":\"e1\",\"sources\":[\"m1\",\"m1\"]}]}");
      f.llm.enqueueText("现场已接续，", "下一步请监控侧验证。");
      f.llm.onRequest = request -> {
        if (f.llm.requestCount() != 2) return;
        long id = f.chatService.active(actor).id();
        context.getBean(AgentEventBus.class).subscribe(id, frame -> {
          if (frame.type() != com.astra.agent.run.AgentTraceType.RUN_FINISHED) return;
          var other = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(
              jdbcUrl, username, password));
          published.add(other.queryForObject("""
              SELECT COUNT(*) FROM agent_trace_event t JOIN agent_run r ON r.id=t.run_id
              JOIN agent_message m ON m.id=r.output_message_id
              WHERE t.run_id=? AND t.trace_type='run_finished' AND r.run_status='SUCCEEDED'
                AND t.payload->>'$.answerItems[0].sources[0].ref.id'='803'
              """, Integer.class, id));
        });
      };
      long id = f.chatService.createRun(actor, session.id(), "专线进展如何？", null, null, "query").runId();
      assertThat(f.runStatus(id)).isEqualTo("SUCCEEDED");
      assertThat(published).containsExactly(1);
      assertThat(f.llm.requests.subList(1, 3)).allMatch(r -> r.tools().isEmpty());
      var history = f.chatService.getRunDetail(actor, id).traceEvents();
      history.forEach(event -> TraceSchemaAssert.assertValid(event, mapper));
      var last = history.get(history.size() - 1);
      var items = mapper.valueToTree(last.payload()).path("answerItems");
      assertThat(items.at("/0/event/code").asText()).isEqualTo("YS-1102");
      assertThat(items.at("/0/sources").size()).isOne();
      assertThat(items.at("/0/sources/0/label").asText()).contains("传输维护协同群", "黄博");
      assertThat(f.chatService.visibleFrames(actor, id, context.getBean(AgentTraceService.class)
          .replay(id, last.seq() - 1))).containsExactly(last);
      assertThat(history.toString()).doesNotContain("eventRef", "内部消息");
      // Same user can still read both the event and the original message, but the link was removed.
      f.jdbc.update("UPDATE wb_event_evidence SET message_id=804 WHERE event_id=2");
      var revoked = f.chatService.getRunDetail(actor, id).traceEvents();
      assertThat(revoked).extracting(e -> e.seq()).containsExactlyElementsOf(
          history.stream().map(e -> e.seq()).toList());
      assertThat(revoked.toString()).contains("不可访问").doesNotContain(
          "answerItems", "现场已接续", "传输维护协同群", "黄博");
      f.setUserStatus(USER_MAIN, "DISABLED");
      assertThatThrownBy(() -> f.chatService.getRunDetail(actor, id)).isInstanceOf(BusinessException.class);
      assertThat(f.llm.requestCount()).isEqualTo(3);
    });
  }

  @Test
  void realWorkbenchFiltersPagesClipsParentsAndRevokesHistory() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      var actor = f.actor(USER_MAIN);
      assertThat(context.getBean(WorkbenchQueryService.class)).isInstanceOf(WorkbenchQueryServiceImpl.class);
      f.jdbc.update("INSERT INTO wb_event(id,code,title,state) VALUES(3,'HIDDEN-3','隐藏父事件','')");
      f.jdbc.update("""
          INSERT INTO wb_question_thread(id,code,event_id,title,question_text,asked_by,asked_at,assignee_id,status)
          VALUES (31,'Q31',3,'本人可见问题','进展待确认',11,NOW(),8,'OPEN'),
                 (32,'Q32',2,'已回复问题','进展已确认',11,NOW(),8,'REPLIED')
          """);
      f.jdbc.update("""
          INSERT INTO wb_task(id,code,event_id,task_text,owner_id,status) VALUES
          (41,'T41',2,'复测甲',8,'ASSIGNED'),(42,'T42',2,'复测乙',8,'ASSIGNED'),
          (43,'T43',2,'复测丙',8,'COMPLETED'),(44,'T44',2,'复测丁',11,'ASSIGNED'),
          (45,'T45',3,'复测隐藏任务',8,'ASSIGNED'),(46,'T46',2,'其他事项',8,'ASSIGNED')
          """);
      var session = f.chatService.createSession(actor, "查询", List.of(), "session");
      f.llm.enqueueToolCall("tasks", "query_workbench", """
          {"type":"TASK","filter":"mine","quickFilter":"myTasks","q":"复测","page":2,"pageSize":1}
          """);
      f.llm.enqueueToolCall("questions", "query_workbench", """
          {"type":"QUESTION","filter":"all","quickFilter":"awaitingReply","q":"进展"}
          """);
      f.llm.enqueueToolCall("events", "query_workbench", """
          {"type":"EVENT","filter":"all","q":"YS-1102"}
          """);
      f.llm.enqueueText("旧卡片的结论");
      long run = f.chatService.createRun(actor, session.id(), "查询工作台", null, null, "query").runId();
      var calls = f.toolCalls.findByRunId(run);
      assertThat(calls).hasSize(3).allMatch(c -> c.status() == ToolCallStatus.SUCCEEDED);
      var mapper = context.getBean(ObjectMapper.class);
      var task = mapper.valueToTree(calls.get(0).resultData());
      assertThat(task.at("/data/page").asInt()).isEqualTo(2);
      assertThat(task.at("/data/total").asInt()).isEqualTo(2);
      assertThat(task.at("/data/counts/mine").asInt()).isEqualTo(2);
      assertThat(task.at("/data/items").size()).isOne();
      assertThat(task.at("/refs/0/code").asText()).isEqualTo("T42");
      assertThat(task.at("/refs/0/eventId").asLong()).isEqualTo(2);
      var question = mapper.valueToTree(calls.get(1).resultData());
      assertThat(question.at("/data/total").asInt()).isOne();
      assertThat(question.at("/refs/0/code").asText()).isEqualTo("Q31");
      assertThat(question.at("/refs/0").has("eventId")).isFalse();
      assertThat(mapper.valueToTree(calls.get(2).resultData()).at("/refs/0/code").asText())
          .isEqualTo("YS-1102");
      var detail = f.chatService.getRunDetail(actor, run);
      assertThat(detail.traceEvents().toString()).contains("T42", "Q31", "YS-1102")
          .doesNotContain("复测乙", "本人可见问题", "HIDDEN-3");
      assertThat(f.llm.requests.get(3).messages().toString()).contains("复测乙", "本人可见问题")
          .doesNotContain("复测甲", "复测丙", "复测丁", "复测隐藏任务", "HIDDEN-3", "隐藏父事件");
      f.jdbc.update("DELETE FROM chat_conversation_member WHERE user_id=8 AND conversation_id=4");
      assertThatThrownBy(() -> f.chatService.getRunDetail(actor, run)).isInstanceOf(BusinessException.class);
      assertThat(f.chatService.getSessionDetail(actor, session.id(), null).messages().toString())
          .doesNotContain("旧卡片的结论");
    });
  }

  @Test
  void fourKindsOfContextArePersistedReplacedClearedAndRechecked() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      var actor = f.actor(USER_MAIN);
      f.jdbc.update("""
          INSERT INTO wb_question_thread(id,code,event_id,title,question_text,asked_by,asked_at,assignee_id,status)
          VALUES (2,'Q2',2,'事件内问题','处理进展',11,NOW(),8,'OPEN')
          """);
      var event = new AgentContextRef(AgentContextRefType.EVENT, 2);
      var refs = List.of(event, new AgentContextRef(AgentContextRefType.QUESTION, 2),
          new AgentContextRef(AgentContextRefType.CONVERSATION, 4), new AgentContextRef(AgentContextRefType.MESSAGE, 803));
      var duplicated = new ArrayList<>(refs);
      duplicated.add(event);
      var session = f.chatService.createSession(actor, "混合", duplicated, "session");
      assertThat(session.contextRefs()).containsExactlyElementsOf(refs);
      f.llm.enqueueText("可见时的回答");
      long run = f.chatService.createRun(actor, session.id(), "继承", null, null, "inherit").runId();
      assertThat(f.llm.requests.get(0).messages().get(0).content())
          .contains("eventId=2", "questionId=2", "conversationId=4", "messageId=803");
      assertThat(f.chatService.getSessionDetail(actor, session.id(), null).messages().get(0).contextRefs())
          .containsExactlyElementsOf(refs);
      for (var replacement : List.of(List.of(event), List.<AgentContextRef>of())) {
        f.llm.enqueueText("已更新");
        f.chatService.createRun(actor, session.id(), "替换", replacement, null, "replace");
        assertThat(f.chatService.getSessionDetail(actor, session.id(), null).session().contextRefs())
            .isEqualTo(replacement);
      }
      f.jdbc.update("DELETE FROM chat_conversation_member WHERE conversation_id=4 AND user_id=8");
      assertThatThrownBy(() -> f.chatService.getRunDetail(actor, run)).isInstanceOf(BusinessException.class);
      assertThatThrownBy(() -> f.chatService.createRun(actor, session.id(), "失权", refs, null, "revoked"))
          .isInstanceOf(BusinessException.class);
      assertThat(f.chatService.active(actor)).isNull();
    });
  }

  @Test
  void stableCoreSummarizesEveryC005Message() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      assertThat(context.getBean(MessageQuery.class)).isInstanceOf(MessageQueryImpl.class);
      f.clearAll();
      var seed = Path.of("../../database/02_seed_sample.sql").toAbsolutePath().normalize();
      mysql.copyFileToContainer(MountableFile.forHostPath(seed), "/tmp/astra-c005.sql");
      var loaded = mysql.execInContainer("sh", "-c",
          "MYSQL_PWD=\"$MYSQL_ROOT_PASSWORD\" mysql --default-character-set=utf8mb4 -uroot astra "
              + "< /tmp/astra-c005.sql");
      assertThat(loaded.getExitCode()).as(loaded.getStderr()).isZero();
      f.configureModel();
      var actor = f.actor(2);
      var session = f.chatService.createSession(actor, "C005", List.of(), "c005");
      var expected = new LinkedHashMap<Long, String>();
      f.jdbc.query("SELECT id, content FROM chat_message WHERE conversation_id=5 "
          + "AND sent_at >= '2026-11-01' AND sent_at < '2026-12-01' ORDER BY sent_at,id",
          (org.springframework.jdbc.core.RowCallbackHandler) row -> {
            expected.put(row.getLong("id"), row.getString("content"));
          });
      assertThat(expected).hasSize(1500);
      var actual = new LinkedHashMap<Long, String>();
      var batches = new LinkedHashMap<String, List<String>>();
      var attempts = new ArrayList<String>();
      var parts = new LinkedHashMap<Long, Integer>();
      var mapper = context.getBean(ObjectMapper.class);
      f.llm.enqueueToolCall("range", "summarize_conversation", """
          {"conversationId":5,"range":"DATE_RANGE","fromDate":"2026-11-01","toDate":"2026-11-30"}
          """);
      f.llm.onRequest = req -> {
        if (!req.tools().isEmpty()) {
          if (!batches.isEmpty()) f.llm.enqueueText("已汇总");
          return;
        }
        var data = AgentJson.read(mapper, req.messages().get(1).content(),
            com.fasterxml.jackson.databind.JsonNode.class);
        String key = data.path("batch").asText();
        attempts.add(key);
        if (attempts.size() == 1) {
          f.llm.steps.add(new StubLlm.Step(List.of(
              new LlmStreamEvent.Failed("LLM_UPSTREAM_ERROR", "短暂失败", true))));
          return;
        }
        List<String> children = new ArrayList<>();
        long source = 0;
        for (var item : data.path("items")) {
          if (item.has("id")) {
            source = item.path("id").asLong();
            assertThat(item.path("part").asInt()).isEqualTo(parts.merge(source, 1, Integer::sum));
            actual.merge(source, item.path("content").asText(), String::concat);
          } else {
            children.add(item.path("batch").asText());
            assertThat(batches).containsKey(item.path("batch").asText());
            assertThat(item.path("summary").asText()).isEqualTo(item.path("batch").asText());
            source = item.path("sourceIds").path(0).asLong();
          }
        }
        assertThat(batches.put(key, children)).isNull();
        f.llm.enqueueText(AgentJson.write(mapper, Map.of("summary", key, "sourceIds", List.of(source))));
      };
      var created = f.chatService.createRun(actor, session.id(), "总结十一月",
          List.of(new com.astra.agent.session.AgentContextRef(
              com.astra.agent.session.AgentContextRefType.CONVERSATION, 5)), null, "c005");
      long id = created.runId();
      assertThat(f.runStatus(id)).isEqualTo("SUCCEEDED");
      assertThat(attempts.get(1)).isEqualTo(attempts.get(0));
      assertThat(f.llm.requests.get(2)).isEqualTo(f.llm.requests.get(1));
      assertThat(attempts).hasSize(batches.size() + 1);
      assertThat(actual).containsExactlyEntriesOf(expected);
      assertThat(actual.keySet()).startsWith(161L).endsWith(9945L);
      var children = batches.values().stream().flatMap(List::stream).toList();
      assertThat(children).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(
          batches.keySet().stream().limit(batches.size() - 1L).toList());
      var coverage = mapper.readTree(f.tracePayload(id, "tool_result", "coverage"));
      assertThat(coverage.path("state").asText()).isEqualTo("COMPLETE");
      for (String field : List.of("readCount", "processedCount", "totalCount")) {
        assertThat(coverage.path(field).asInt()).isEqualTo(1500);
      }
      var replay = context.getBean(AgentTraceService.class).replay(id, 2);
      replay.forEach(e -> TraceSchemaAssert.assertValid(e, mapper));
      var pages = replay.stream().map(e -> mapper.valueToTree(e.payload()).path("progress"))
          .filter(p -> "READ".equals(p.path("phase").asText()) && p.path("readCount").asInt() > 0)
          .map(p -> p.path("readCount").asInt()).toList();
      assertThat(pages).containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, 15)
          .map(i -> i * 100).boxed().toList());
      long maps = batches.values().stream().filter(List::isEmpty).count();
      assertThat(batches.size() - maps).isGreaterThan(1);
      System.out.printf("Core C005: %d unique 161..9945; pages=15 MAP=%d REDUCE=%d edges=%d retries=1 COMPLETE%n",
          actual.size(), maps, batches.size() - maps, children.size());
    });
  }

  @Test
  void selectedMessageToEditedQuestionPersistsOnlyApprovedTextAndReplays() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      var actor = f.actor(USER_MAIN);
      f.llm.enqueueToolCall("read", "summarize_conversation", "{\"conversationId\":4,\"messageIds\":[803]}");
      f.llm.enqueueText("{\"summary\":\"已汇总\",\"sourceIds\":[803]}");
      long run = f.startRun("create_question", "{\"eventId\":2,\"title\":\"待补充\"}", "已创建");
      assertThat(f.runStatus(run)).isEqualTo("WAITING_APPROVAL");
      long id = f.approvalId(run);
      assertThat(f.approvals.pending(actor, id).missingFields()).contains("questionText", "sourceMessageIds");
      String text = "请核实压缩机更换安排";
      var edited = Map.<String, Object>of("eventId", 2, "title", "更换安排",
          "questionText", text, "sourceMessageIds", List.of(803), "assigneeId", 8);
      var invalid = new LinkedHashMap<>(edited);
      invalid.put("sourceMessageIds", List.of(900));
      assertThatThrownBy(() -> f.approvals.confirm(actor, id, invalid, "hidden"))
          .isInstanceOf(BusinessException.class);
      assertThat(f.runStatus(run)).isEqualTo("WAITING_APPROVAL");
      assertThat(f.approvalDecision(id)).isNull();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isZero();
      var simultaneous = runTogether(() -> f.approvals.confirm(actor, id, edited, "confirm"),
          () -> f.approvals.confirm(actor, id, edited, "same"));
      for (var outcome : simultaneous) {
        assertThat(outcome.error()).isNull();
        assertThat(((AgentViews.ApprovalResult) outcome.value()).toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      }
      f.approvals.confirm(actor, id, edited, "repeat");
      assertThat(f.runStatus(run)).isEqualTo("SUCCEEDED");
      assertThat(f.jdbc.queryForObject("SELECT question_text FROM wb_question_thread WHERE event_id=2",
          String.class)).isEqualTo(text);
      assertThat(f.count("wb_question_source_message")).isOne();
      assertThat(f.auditCount(AuditAction.QUESTION_CREATED, "SUCCESS")).isOne();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isOne();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isOne();
      assertThat(f.jdbc.queryForList("SELECT summary FROM audit_log", String.class).toString())
          .contains("questionText", "sourceMessageIds").doesNotContain(text, "待补充", "更换安排", "已汇总");
      assertThat(f.chatService.getRunDetail(actor, run).traceEvents().toString())
          .doesNotContain(text, "待补充", "更换安排", "已汇总");
      assertThat(f.traceCount(run, "approval_decided")).isOne();
      assertThat(f.traceCount(run, "tool_result")).isEqualTo(2);
      assertThat(f.traceCount(run, "run_finished")).isOne();
      assertThat(f.chatService.getRunDetail(actor, run).toString()).contains("COMPLETE", "changedFields")
          .doesNotContain(text);
      assertThat(f.llm.requests.get(3).messages().toString()).contains(text).doesNotContain("待补充");
    });
  }

  @Test
  void summaryRoundTripsThroughMysqlAndCoreChecksVisibility() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      long id = f.startRun("summarize_conversation", "{\"conversationId\":4,\"messageIds\":[803]}",
          "{\"summary\":\"已完成\",\"sourceIds\":[803]}");
      assertThat(f.runStatus(id)).isEqualTo("SUCCEEDED");
      assertThat(f.toolStatus(id)).isEqualTo("SUCCEEDED");
      var messages = f.llm.requests.get(2).messages();
      String content = messages.get(messages.size() - 1).content();
      assertThat(content.length()).isLessThanOrEqualTo(4000);
      var root = AgentJson.read(context.getBean(ObjectMapper.class), content,
          com.fasterxml.jackson.databind.JsonNode.class);
      assertThat(root.at("/data/coverage/state").asText()).isEqualTo("COMPLETE");
      assertThat(root.at("/data/coverage/processedCount").asInt()).isOne();
      assertThat(root.at("/refs/1/id").asLong()).isEqualTo(803L);
      long denied = f.startRun("summarize_conversation",
          "{\"conversationId\":4,\"messageIds\":[803,900]}", "无法读取。");
      assertThat(f.toolStatus(denied)).isEqualTo("FAILED");
      assertThat(f.tracePayload(denied, "tool_result", "resultSummary"))
          .isEqualTo("部分消息不存在或不可访问");
    });
  }

  @Test
  void createQuestionApprovalUsesProductionChainAndWritesExactlyOnce() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      assertThat(f.context.getBean(CurrentUserProvider.class))
          .isInstanceOf(CurrentUserServiceImpl.class);
      assertThat(f.context.getBean(ConversationQuery.class))
          .isInstanceOf(ConversationQueryImpl.class);
      assertThat(f.context.getBean(MessageQuery.class)).isInstanceOf(MessageQueryImpl.class);
      assertThat(f.context.getBean(UserDirectoryQuery.class))
          .isInstanceOf(DirectoryService.class);
      assertThat(f.audit.delegate()).isInstanceOf(AuditServiceImpl.class);
      assertThat(f.context.getBean(WorkbenchQueryService.class))
          .isInstanceOf(WorkbenchQueryServiceImpl.class);
      assertThat(f.questions.delegate()).isInstanceOf(QuestionCommandServiceImpl.class);
      assertThat(f.tasks.delegate()).isInstanceOf(TaskCommandServiceImpl.class);

      long runId = f.startRun("create_question", f.questionArguments(), "问题单已创建完成。");
      assertThat(f.runStatus(runId)).isEqualTo("WAITING_APPROVAL");
      long toolCallId = f.toolCallId(runId);
      long approvalId = f.approvalId(runId);
      assertThat(f.toolStatus(runId)).isEqualTo("PENDING_APPROVAL");
      assertThat(f.approvalDecision(approvalId)).isNull();
      assertThat(f.count("wb_question_thread")).isZero();
      assertThat(f.count("wb_question_source_message")).isZero();
      assertThat(f.auditCount(AuditAction.QUESTION_CREATED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isZero();
      assertThat(f.traceCount(runId, "approval_required")).isEqualTo(1);

      AgentViews.ApprovalResult result = f.approvals.confirm(
          f.actor(USER_MAIN), approvalId, "req_confirm_question");

      assertThat(result.decision()).isEqualTo(ApprovalDecision.APPROVED);
      assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.runStatus(runId)).isEqualTo("SUCCEEDED");
      assertThat(f.toolStatus(runId)).isEqualTo("SUCCEEDED");
      Map<String, Object> question = f.jdbc.queryForMap("SELECT * FROM wb_question_thread");
      assertThat(((Number) question.get("event_id")).longValue()).isEqualTo(EVENT_ID);
      assertThat(question.get("title")).isEqualTo("空调保修");
      assertThat(((Number) question.get("asked_by")).longValue()).isEqualTo(USER_MAIN);
      assertThat(((Number) question.get("assignee_id")).longValue()).isEqualTo(USER_MAIN);
      assertThat(question.get("status")).isEqualTo("OPEN");
      assertThat(String.valueOf(question.get("code"))).startsWith("Q-N");
      assertThat(f.count("wb_question_source_message")).isEqualTo(1);
      assertThat(f.jdbc.queryForObject(
          "SELECT message_id FROM wb_question_source_message", Long.class))
          .isEqualTo(MESSAGE_ID);
      assertThat(f.auditCount(AuditAction.QUESTION_CREATED, "SUCCESS")).isEqualTo(1);
      Map<String, Object> questionAudit = f.jdbc.queryForMap(
          "SELECT * FROM audit_log WHERE action_type = 'QUESTION_CREATED'");
      assertThat(((Number) questionAudit.get("actor_id")).longValue()).isEqualTo(USER_MAIN);
      assertThat(((Number) questionAudit.get("target_id")).longValue())
          .isEqualTo(((Number) question.get("id")).longValue());
      assertThat(questionAudit.get("target_code")).isEqualTo(question.get("code"));
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isZero();
      assertThat(f.tracePayload(runId, "tool_result", "status")).isEqualTo("SUCCEEDED");
      String resultData = f.jdbc.queryForObject(
          "SELECT CAST(result_data AS CHAR) FROM agent_tool_call WHERE id = ?",
          String.class, toolCallId);
      assertThat(resultData).contains("QUESTION")
          .contains(String.valueOf(((Number) question.get("id")).longValue()))
          .contains(String.valueOf(question.get("code")));

      int tracesBeforeReplay = f.traceCount(runId);
      AgentViews.ApprovalResult replay = f.approvals.confirm(
          f.actor(USER_MAIN), approvalId, "req_confirm_question_replay");
      assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.count("wb_question_thread")).isEqualTo(1);
      assertThat(f.count("wb_question_source_message")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.QUESTION_CREATED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isEqualTo(1);
      assertThat(f.traceCount(runId)).isEqualTo(tracesBeforeReplay);

      // Opposite-direction reject after a committed approval returns 409 and never duplicates writes.
      assertThat(ErrorCode.APPROVAL_ALREADY_DECIDED.httpStatus()).isEqualTo(409);
      assertThatThrownBy(() -> f.approvals.reject(f.actor(USER_MAIN), approvalId, "太晚",
          "req_reject_after_approve"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
      assertThat(f.count("wb_question_thread")).isEqualTo(1);
      assertThat(f.count("wb_question_source_message")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_REJECTED, "SUCCESS")).isZero();
      assertThat(f.traceCount(runId)).isEqualTo(tracesBeforeReplay);
    });
  }

  @Test
  void createTaskApprovalUsesProductionChainAndWritesExactlyOnce() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      long runId = f.startRun("create_task", f.taskArguments(), "任务已创建完成。");

      assertThat(f.runStatus(runId)).isEqualTo("WAITING_APPROVAL");
      long toolCallId = f.toolCallId(runId);
      long approvalId = f.approvalId(runId);
      assertThat(f.count("wb_task")).isZero();
      assertThat(f.count("wb_task_source_message")).isZero();
      assertThat(f.auditCount(AuditAction.TASK_CREATED, "SUCCESS")).isZero();

      AgentViews.ApprovalResult result = f.approvals.confirm(
          f.actor(USER_MAIN), approvalId, "req_confirm_task");

      assertThat(result.decision()).isEqualTo(ApprovalDecision.APPROVED);
      assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.runStatus(runId)).isEqualTo("SUCCEEDED");
      assertThat(f.toolStatus(runId)).isEqualTo("SUCCEEDED");
      Map<String, Object> task = f.jdbc.queryForMap("SELECT * FROM wb_task");
      assertThat(((Number) task.get("event_id")).longValue()).isEqualTo(EVENT_ID);
      assertThat(task.get("task_text")).isEqualTo("联系厂家更换压缩机");
      assertThat(((Number) task.get("owner_id")).longValue()).isEqualTo(USER_OTHER);
      assertThat(((Number) task.get("created_by")).longValue()).isEqualTo(USER_MAIN);
      assertThat(task.get("status")).isEqualTo("ASSIGNED");
      assertThat(task.get("due_text")).isEqualTo("2026-12-31");
      assertThat(String.valueOf(task.get("code"))).startsWith("TASK-N");
      assertThat(f.count("wb_task_source_message")).isEqualTo(1);
      assertThat(f.jdbc.queryForObject(
          "SELECT message_id FROM wb_task_source_message", Long.class))
          .isEqualTo(MESSAGE_ID);
      assertThat(f.auditCount(AuditAction.TASK_CREATED, "SUCCESS")).isEqualTo(1);
      Map<String, Object> taskAudit = f.jdbc.queryForMap(
          "SELECT * FROM audit_log WHERE action_type = 'TASK_CREATED'");
      assertThat(((Number) taskAudit.get("actor_id")).longValue()).isEqualTo(USER_MAIN);
      assertThat(((Number) taskAudit.get("target_id")).longValue())
          .isEqualTo(((Number) task.get("id")).longValue());
      assertThat(taskAudit.get("target_code")).isEqualTo(task.get("code"));
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isEqualTo(1);
      assertThat(f.tracePayload(runId, "tool_result", "status")).isEqualTo("SUCCEEDED");
      String resultData = f.jdbc.queryForObject(
          "SELECT CAST(result_data AS CHAR) FROM agent_tool_call WHERE id = ?",
          String.class, toolCallId);
      assertThat(resultData).contains("TASK")
          .contains(String.valueOf(((Number) task.get("id")).longValue()))
          .contains(String.valueOf(task.get("code")));

      AgentViews.ApprovalResult replay = f.approvals.confirm(
          f.actor(USER_MAIN), approvalId, "req_confirm_task_replay");
      assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.count("wb_task")).isEqualTo(1);
      assertThat(f.count("wb_task_source_message")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.TASK_CREATED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isEqualTo(1);
    });
  }

  @Test
  void ownerOnlyAndFreshDatabaseIdentityAreEnforced() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      long runId = f.startRun("create_question", f.questionArguments(), "恢复权限后创建成功。");
      long approvalId = f.approvalId(runId);
      CurrentUser staleOwner = f.actor(USER_MAIN);

      assertThatThrownBy(() -> f.approvals.confirm(f.actor(USER_OTHER), approvalId, "req_other"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
      assertThatThrownBy(() -> f.approvals.reject(f.actor(USER_OTHER), approvalId, null,
          "req_other_reject"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
      assertThatThrownBy(() -> f.chatService.cancelRun(f.actor(USER_OTHER), runId, "req_other_cancel"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
      assertThatThrownBy(() -> f.approvals.confirm(f.actor(USER_ADMIN), approvalId, "req_admin"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
      assertThatThrownBy(() -> f.approvals.reject(f.actor(USER_ADMIN), approvalId, null,
          "req_admin_reject"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
      assertThatThrownBy(() -> f.chatService.cancelRun(f.actor(USER_ADMIN), runId, "req_admin_cancel"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
      assertThat(f.approvalDecision(approvalId)).isNull();
      assertThat(f.toolStatus(runId)).isEqualTo("PENDING_APPROVAL");
      assertThat(f.runStatus(runId)).isEqualTo("WAITING_APPROVAL");
      assertThat(f.count("wb_question_thread")).isZero();

      f.setUserStatus(USER_MAIN, "DISABLED");
      assertThatThrownBy(() -> f.approvals.confirm(staleOwner, approvalId, "req_disabled"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.AUTH_ACCOUNT_DISABLED));
      assertThatThrownBy(() -> f.approvals.reject(staleOwner, approvalId, null,
          "req_disabled_reject"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.AUTH_ACCOUNT_DISABLED));
      assertThat(f.approvalDecision(approvalId)).isNull();
      assertThat(f.count("wb_question_thread")).isZero();
      f.setUserStatus(USER_MAIN, "ACTIVE");

      f.setUserRole(USER_MAIN, "ADMIN");
      assertThatThrownBy(() -> f.approvals.confirm(staleOwner, approvalId, "req_role_revoked"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
      assertThat(f.approvalDecision(approvalId)).isNull();
      assertThat(f.count("wb_question_thread")).isZero();
      f.setUserRole(USER_MAIN, "OPS");

      AgentViews.ApprovalResult confirmed = f.approvals.confirm(
          staleOwner, approvalId, "req_restored_owner");
      assertThat(confirmed.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.runStatus(runId)).isEqualTo("SUCCEEDED");
      assertThat(f.count("wb_question_thread")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.QUESTION_CREATED, "SUCCESS")).isEqualTo(1);

      // The async runtime reloads the run owner from the database before calling the model.
      long llmCallsBefore = f.llm.requestCount();
      f.setUserStatus(USER_MAIN, "DISABLED");
      AgentViews.Session session = f.chatService.createSession(staleOwner, "停用运行", List.of(),
          "req_disabled_session");
      AgentViews.RunCreated disabledRun = f.chatService.createRun(staleOwner, session.id(),
          "不应调用模型", List.of(), null, "req_disabled_run");
      assertThat(f.runStatus(disabledRun.runId())).isEqualTo("FAILED");
      assertThat(f.jdbc.queryForObject("SELECT error_code FROM agent_run WHERE id = ?",
          String.class, disabledRun.runId())).isEqualTo("AUTH_ACCOUNT_DISABLED");
      assertThat(f.llm.requestCount()).isEqualTo(llmCallsBefore);
      f.setUserStatus(USER_MAIN, "ACTIVE");

    });
  }

  @Test
  void editedSourceRevokedAfterApprovalCommitStopsExecutionWithoutRetry() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      var owner = f.actor(USER_MAIN);
      f.jdbc.update("INSERT INTO chat_conversation_member(conversation_id,user_id) VALUES(6,8)");
      long run = f.startRun("create_question", f.questionArguments(), "写入失败");
      long id = f.approvalId(run);
      var edited = Map.<String, Object>of("title", "编辑提案", "questionText", "批准后撤权测试",
          "sourceMessageIds", List.of(900));
      // Observe the committed version from another connection, then revoke just its new source.
      f.audit.afterApproval = () -> {
        var independent = new JdbcTemplate(
            new org.springframework.jdbc.datasource.DriverManagerDataSource(jdbcUrl, username, password));
        assertThat(independent.queryForObject("""
            SELECT approved_arguments->>'$.sourceMessageIds[0]' FROM agent_tool_approval
             WHERE decision='APPROVED' AND id=?
            """, String.class, id)).isEqualTo("900");
        assertThat(independent.update(
            "DELETE FROM chat_conversation_member WHERE conversation_id=6 AND user_id=8")).isOne();
      };
      var result = f.approvals.confirm(owner, id, edited, "revoked");
      assertThat(result.decision()).isEqualTo(ApprovalDecision.APPROVED);
      assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
      f.jdbc.update("INSERT INTO chat_conversation_member(conversation_id,user_id) VALUES(6,8)");
      assertThat(f.approvals.confirm(owner, id, edited, "repeat").toolStatus()).isEqualTo(ToolCallStatus.FAILED);
      assertThat(f.count("wb_question_thread")).isZero();
      assertThat(f.count("wb_question_source_message")).isZero();
      assertThat(f.auditCount(AuditAction.QUESTION_CREATED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isOne();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isOne();
      assertThat(f.traceCount(run, "approval_decided")).isOne();
      assertThat(f.traceCount(run, "tool_result")).isOne();
    });
  }

  @Test
  void executorRechecksActiveBusinessRoleBeforeApprovedWrite() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      long runId = f.startRun("create_question", f.questionArguments(), "二次校验后创建成功。");
      long toolCallId = f.toolCallId(runId);
      long approvalId = f.approvalId(runId);
      // Simulate a decision persisted before execution, then revoke the owner's permission.
      f.jdbc.update("UPDATE agent_tool_approval SET decision = 'APPROVED', decided_at = NOW(3), "
          + "approved_arguments = ? WHERE id = ?", f.questionArguments(), approvalId);
      f.jdbc.update("UPDATE agent_tool_call SET call_status = 'APPROVED' WHERE id = ?", toolCallId);
      f.setUserRole(USER_MAIN, "ADMIN");

      assertThatThrownBy(() -> f.executor.execute(toolCallId, approvalId, "req_exec_admin"))
          .isInstanceOf(RuntimeException.class);
      assertThat(f.count("wb_question_thread")).isZero();
      assertThat(f.toolStatus(runId)).isEqualTo("APPROVED");

      f.setUserRole(USER_MAIN, "OPS");
      f.setUserStatus(USER_MAIN, "DISABLED");
      assertThatThrownBy(() -> f.executor.execute(toolCallId, approvalId, "req_exec_disabled"))
          .isInstanceOf(RuntimeException.class);
      assertThat(f.count("wb_question_thread")).isZero();
      assertThat(f.toolStatus(runId)).isEqualTo("APPROVED");

      f.setUserStatus(USER_MAIN, "ACTIVE");
      var executed = f.executor.execute(toolCallId, approvalId, "req_exec_restored");
      assertThat(executed.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.count("wb_question_thread")).isEqualTo(1);
      var replay = f.executor.execute(toolCallId, approvalId, "req_exec_replay");
      assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.count("wb_question_thread")).isEqualTo(1);
    });
  }

  @Test
  void rejectExpiryAndCancelKeepDocumentedStatesAndNoBusinessWrites() {
    runner().run(context -> {
      Fixture f = new Fixture(context);

      long rejectedRun = f.startRun("create_question", f.questionArguments(), "已拒绝，不创建。");
      long rejectedApproval = f.approvalId(rejectedRun);
      AgentViews.ApprovalResult rejected = f.approvals.reject(f.actor(USER_MAIN),
          rejectedApproval, "不需要", "req_reject");
      assertThat(rejected.decision()).isEqualTo(ApprovalDecision.REJECTED);
      assertThat(rejected.toolStatus()).isEqualTo(ToolCallStatus.REJECTED);
      assertThat(f.runStatus(rejectedRun)).isEqualTo("SUCCEEDED");
      assertThat(f.count("wb_question_thread")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_REJECTED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.QUESTION_CREATED, "SUCCESS")).isZero();
      assertThat(f.tracePayload(rejectedRun, "approval_decided", "decision"))
          .isEqualTo("REJECTED");
      assertThat(f.tracePayload(rejectedRun, "tool_result", "status")).isEqualTo("REJECTED");
      assertThatThrownBy(() -> f.approvals.confirm(f.actor(USER_MAIN), rejectedApproval,
          "req_reject_then_confirm"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));

      // Same-direction reject retry is an idempotent replay with no duplicate audit/trace rows.
      int rejectedTraces = f.traceCount(rejectedRun);
      AgentViews.ApprovalResult rejectedReplay = f.approvals.reject(f.actor(USER_MAIN),
          rejectedApproval, "不需要", "req_reject_replay");
      assertThat(rejectedReplay.decision()).isEqualTo(ApprovalDecision.REJECTED);
      assertThat(rejectedReplay.toolStatus()).isEqualTo(ToolCallStatus.REJECTED);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_REJECTED, "SUCCESS")).isEqualTo(1);
      assertThat(f.traceCount(rejectedRun)).isEqualTo(rejectedTraces);
      assertThat(f.count("wb_question_thread")).isZero();

      long expiredRun = f.startRun("create_question", f.questionArguments(), "审批已过期。");
      long expiredApproval = f.approvalId(expiredRun);
      f.jdbc.update("UPDATE agent_tool_approval SET expires_at = DATE_SUB(NOW(3), "
          + "INTERVAL 1 MINUTE) WHERE id = ?", expiredApproval);
      assertThatThrownBy(() -> f.approvals.confirm(f.actor(USER_MAIN), expiredApproval,
          "req_expired_confirm"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
      assertThat(f.approvalDecision(expiredApproval)).isEqualTo("REJECTED");
      assertThat(f.jdbc.queryForObject("SELECT note FROM agent_tool_approval WHERE id = ?",
          String.class, expiredApproval)).contains("过期");
      assertThat(f.toolStatus(expiredRun)).isEqualTo("CANCELLED");
      assertThat(f.runStatus(expiredRun)).isEqualTo("SUCCEEDED");
      assertThat(f.count("wb_question_thread")).isZero();
      assertThat(f.tracePayload(expiredRun, "approval_decided", "toolStatus"))
          .isEqualTo("CANCELLED");
      assertThat(f.tracePayload(expiredRun, "tool_result", "status")).isEqualTo("CANCELLED");
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_REJECTED, "SUCCESS")).isEqualTo(2);

      long cancelledRun = f.startRun("create_question", f.questionArguments());
      long cancelledApproval = f.approvalId(cancelledRun);
      AgentViews.RunSummary cancelled = f.chatService.cancelRun(f.actor(USER_MAIN),
          cancelledRun, "req_cancel");
      assertThat(cancelled.status().name()).isEqualTo("CANCELLED");
      assertThat(f.approvalDecision(cancelledApproval)).isEqualTo("REJECTED");
      assertThat(f.jdbc.queryForObject("SELECT note FROM agent_tool_approval WHERE id = ?",
          String.class, cancelledApproval)).contains("运行已取消");
      assertThat(f.toolStatus(cancelledRun)).isEqualTo("CANCELLED");
      assertThat(f.count("wb_question_thread")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_RUN_CANCELLED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_REJECTED, "SUCCESS")).isEqualTo(3);
      assertThat(f.tracePayload(cancelledRun, "tool_result", "status")).isEqualTo("CANCELLED");
      assertThat(f.tracePayload(cancelledRun, "run_finished", "status")).isEqualTo("CANCELLED");
      assertThatThrownBy(() -> f.approvals.confirm(f.actor(USER_MAIN), cancelledApproval,
          "req_cancel_then_confirm"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
      assertThat(f.count("wb_question_thread")).isZero();
    });
  }

  @Test
  void confirmAndCancelConcurrentRequestsLeaveCoherentMysqlState() throws Exception {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      for (int i = 0; i < 4; i++) {
        f.reset();
        long runId = f.startRun("create_question", f.questionArguments(), "并发确认完成。");
        long approvalId = f.approvalId(runId);
        CurrentUser owner = f.actor(USER_MAIN);
        Outcome[] outcomes = runTogether(
            () -> f.approvals.confirm(owner, approvalId, "req_concurrent_confirm"),
            () -> f.chatService.cancelRun(owner, runId, "req_concurrent_cancel"));
        assertThat(f.traceCount(runId, "approval_decided")).isEqualTo(1);
        assertThat(f.traceCount(runId, "tool_result")).isEqualTo(1);
        assertThat(f.traceCount(runId, "run_finished")).isEqualTo(1);
        if (f.count("wb_question_thread") == 1) {
          assertThat(outcomes[0].error()).isNull();
          assertThat(outcomes[1].error()).isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.CONFLICT));
          assertThat(f.approvalDecision(approvalId)).isEqualTo("APPROVED");
          assertThat(f.toolStatus(runId)).isEqualTo("SUCCEEDED");
          assertThat(f.runStatus(runId)).isEqualTo("SUCCEEDED");
          assertThat(f.tracePayload(runId, "tool_result", "status")).isEqualTo("SUCCEEDED");
          assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isEqualTo(1);
          assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isEqualTo(1);
          assertThat(f.auditCount(AuditAction.AGENT_TOOL_REJECTED, "SUCCESS")).isZero();
          assertThat(f.auditCount(AuditAction.AGENT_RUN_CANCELLED, "SUCCESS")).isZero();
        } else {
          assertThat(f.count("wb_question_thread")).isZero();
          assertThat(outcomes[0].error()).isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
          assertThat(outcomes[1].error()).isNull();
          assertThat(f.approvalDecision(approvalId)).isEqualTo("REJECTED");
          assertThat(f.toolStatus(runId)).isEqualTo("CANCELLED");
          assertThat(f.runStatus(runId)).isEqualTo("CANCELLED");
          assertThat(f.tracePayload(runId, "tool_result", "status")).isEqualTo("CANCELLED");
          assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isZero();
          assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isZero();
          assertThat(f.auditCount(AuditAction.AGENT_TOOL_REJECTED, "SUCCESS")).isEqualTo(1);
          assertThat(f.auditCount(AuditAction.AGENT_RUN_CANCELLED, "SUCCESS")).isEqualTo(1);
        }
      }
    });
  }

  @Test
  void confirmAndExpiryConcurrentRequestsLeaveCoherentMysqlState() throws Exception {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      for (int i = 0; i < 3; i++) {
        f.reset();
        long runId = f.startRun("create_question", f.questionArguments(), "过期后继续完成。");
        long approvalId = f.approvalId(runId);
        f.jdbc.update("UPDATE agent_tool_approval SET expires_at = DATE_SUB(NOW(3), "
            + "INTERVAL 1 MINUTE) WHERE id = ?", approvalId);
        CurrentUser owner = f.actor(USER_MAIN);
        Outcome[] outcomes = runTogether(
            () -> f.approvals.confirm(owner, approvalId, "req_confirm_expiry"),
            () -> f.approvals.expirePending());
        assertThat(outcomes[0].error()).isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
        assertThat(outcomes[1].error()).isNull();
        assertThat(f.count("wb_question_thread")).isZero();
        assertThat(f.approvalDecision(approvalId)).isEqualTo("REJECTED");
        assertThat(f.toolStatus(runId)).isEqualTo("CANCELLED");
        assertThat(f.runStatus(runId)).isEqualTo("SUCCEEDED");
        assertThat(f.traceCount(runId, "approval_decided")).isEqualTo(1);
        assertThat(f.traceCount(runId, "tool_result")).isEqualTo(1);
        assertThat(f.tracePayload(runId, "tool_result", "status")).isEqualTo("CANCELLED");
        assertThat(f.auditCount(AuditAction.AGENT_TOOL_REJECTED, "SUCCESS")).isEqualTo(1);
        assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isZero();
        assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isZero();
      }
    });
  }

  @Test
  void workbenchQuestionFailureRollsBackRowsSourceLinksAndAudit() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      long runId = f.startRun("create_question", f.questionArguments(), "工作台失败回滚。");
      long approvalId = f.approvalId(runId);
      f.questions.failAfterCreateRemaining.set(1);

      AgentViews.ApprovalResult result = f.approvals.confirm(
          f.actor(USER_MAIN), approvalId, "req_workbench_question_fail");

      assertThat(result.decision()).isEqualTo(ApprovalDecision.APPROVED);
      assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
      assertThat(f.runStatus(runId)).isEqualTo("SUCCEEDED");
      assertThat(f.count("wb_question_thread")).isZero();
      assertThat(f.count("wb_question_source_message")).isZero();
      assertThat(f.auditCount(AuditAction.QUESTION_CREATED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isEqualTo(1);
      assertThat(f.toolStatus(runId)).isEqualTo("FAILED");
      assertThat(f.tracePayload(runId, "tool_result", "status")).isEqualTo("FAILED");
      AgentViews.ApprovalResult replay = f.approvals.confirm(
          f.actor(USER_MAIN), approvalId, "req_workbench_question_replay");
      assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
      assertThat(f.count("wb_question_thread")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isEqualTo(1);
    });
  }

  @Test
  void consecutiveAuditFailuresRollBackThenRetryCreatesQuestionOnce() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      long runId = f.startRun("create_question", f.questionArguments(), "审计重试成功。");
      long approvalId = f.approvalId(runId);
      f.audit.failToolExecutedRemaining.set(2);

      AgentViews.ApprovalResult first = f.approvals.confirm(
          f.actor(USER_MAIN), approvalId, "req_double_audit_fail");

      assertThat(first.decision()).isEqualTo(ApprovalDecision.APPROVED);
      assertThat(first.toolStatus()).isEqualTo(ToolCallStatus.APPROVED);
      assertThat(f.runStatus(runId)).isEqualTo("WAITING_APPROVAL");
      assertThat(f.toolStatus(runId)).isEqualTo("APPROVED");
      assertThat(f.count("wb_question_thread")).isZero();
      assertThat(f.count("wb_question_source_message")).isZero();
      assertThat(f.auditCount(AuditAction.QUESTION_CREATED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isZero();
      assertThat(f.traceCount(runId, "tool_result")).isZero();

      AgentViews.ApprovalResult retried = f.approvals.confirm(
          f.actor(USER_MAIN), approvalId, "req_double_audit_retry");

      assertThat(retried.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.runStatus(runId)).isEqualTo("SUCCEEDED");
      assertThat(f.count("wb_question_thread")).isEqualTo(1);
      assertThat(f.count("wb_question_source_message")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.QUESTION_CREATED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_APPROVED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isZero();
      assertThat(f.traceCount(runId, "tool_result")).isEqualTo(1);
      assertThat(f.tracePayload(runId, "tool_result", "status")).isEqualTo("SUCCEEDED");
      AgentViews.ApprovalResult replay = f.approvals.confirm(
          f.actor(USER_MAIN), approvalId, "req_double_audit_replay");
      assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);
      assertThat(f.count("wb_question_thread")).isEqualTo(1);
      assertThat(f.traceCount(runId, "tool_result")).isEqualTo(1);
    });
  }

  @Test
  void toolSuccessStateUpdateFailureRollsBackTaskRowsLinksAndAudit() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      long runId = f.startRun("create_task", f.taskArguments(), "工具状态更新失败。");
      long approvalId = f.approvalId(runId);
      f.toolCalls.failSuccessUpdateRemaining.set(1);

      AgentViews.ApprovalResult result = f.approvals.confirm(
          f.actor(USER_MAIN), approvalId, "req_success_state_fail");

      assertThat(result.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
      assertThat(f.runStatus(runId)).isEqualTo("SUCCEEDED");
      assertThat(f.count("wb_task")).isZero();
      assertThat(f.count("wb_task_source_message")).isZero();
      assertThat(f.auditCount(AuditAction.TASK_CREATED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isEqualTo(1);
      assertThat(f.toolStatus(runId)).isEqualTo("FAILED");
      assertThat(f.tracePayload(runId, "tool_result", "status")).isEqualTo("FAILED");
      AgentViews.ApprovalResult replay = f.approvals.confirm(
          f.actor(USER_MAIN), approvalId, "req_success_state_replay");
      assertThat(replay.toolStatus()).isEqualTo(ToolCallStatus.FAILED);
      assertThat(f.count("wb_task")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_EXECUTED, "FAILED")).isEqualTo(1);
    });
  }

  @Test
  void cancelRunAuditFailureRollsBackRunApprovalToolAuditAndTrace() {
    runner().run(context -> {
      Fixture f = new Fixture(context);
      long runId = f.startRun("create_question", f.questionArguments());
      long approvalId = f.approvalId(runId);
      f.audit.failToolRejectedRemaining.set(1);

      assertThatThrownBy(() -> f.chatService.cancelRun(f.actor(USER_MAIN), runId,
          "req_cancel_audit_fail"))
          .isInstanceOf(IllegalStateException.class);

      assertThat(f.runStatus(runId)).isEqualTo("WAITING_APPROVAL");
      assertThat(f.approvalDecision(approvalId)).isNull();
      assertThat(f.toolStatus(runId)).isEqualTo("PENDING_APPROVAL");
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_REJECTED, "SUCCESS")).isZero();
      assertThat(f.auditCount(AuditAction.AGENT_RUN_CANCELLED, "SUCCESS")).isZero();
      assertThat(f.traceCount(runId, "approval_decided")).isZero();
      assertThat(f.traceCount(runId, "tool_result")).isZero();
      assertThat(f.traceCount(runId, "run_finished")).isZero();
      assertThat(f.count("wb_question_thread")).isZero();

      AgentViews.RunSummary cancelled = f.chatService.cancelRun(f.actor(USER_MAIN), runId,
          "req_cancel_audit_retry");
      assertThat(cancelled.status().name()).isEqualTo("CANCELLED");
      assertThat(f.approvalDecision(approvalId)).isEqualTo("REJECTED");
      assertThat(f.toolStatus(runId)).isEqualTo("CANCELLED");
      assertThat(f.traceCount(runId, "approval_decided")).isEqualTo(1);
      assertThat(f.traceCount(runId, "tool_result")).isEqualTo(1);
      assertThat(f.traceCount(runId, "run_finished")).isEqualTo(1);
      assertThat(f.tracePayload(runId, "tool_result", "status")).isEqualTo("CANCELLED");
      assertThat(f.auditCount(AuditAction.AGENT_TOOL_REJECTED, "SUCCESS")).isEqualTo(1);
      assertThat(f.auditCount(AuditAction.AGENT_RUN_CANCELLED, "SUCCESS")).isEqualTo(1);
      assertThat(f.count("wb_question_thread")).isZero();
      assertThatThrownBy(() -> f.approvals.confirm(f.actor(USER_MAIN), approvalId,
          "req_cancel_conflict"))
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.APPROVAL_ALREADY_DECIDED));
    });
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
      return new Outcome[] {f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS)};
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

  /** Test fixture backed by real production beans and MySQL rows. */
  static final class Fixture {
    final ApplicationContext context;
    final JdbcTemplate jdbc;
    final AgentChatService chatService;
    final AgentApprovalService approvals;
    final com.astra.agent.approval.ApprovedToolExecutor executor;
    final ModelConfigService modelConfig;
    final CurrentUserProvider currentUsers;
    final StubLlm llm;
    final SwitchableAuditService audit;
    final SwitchableToolCallRepository toolCalls;
    final SwitchableQuestionCommands questions;
    final SwitchableTaskCommands tasks;

    Fixture(ApplicationContext context) {
      this.context = context;
      this.jdbc = new JdbcTemplate(context.getBean(javax.sql.DataSource.class));
      this.chatService = context.getBean(AgentChatService.class);
      this.approvals = context.getBean(AgentApprovalService.class);
      this.executor = context.getBean(com.astra.agent.approval.ApprovedToolExecutor.class);
      this.modelConfig = context.getBean(ModelConfigService.class);
      this.currentUsers = context.getBean(CurrentUserProvider.class);
      this.llm = context.getBean(StubLlm.class);
      this.audit = context.getBean(SwitchableAuditService.class);
      this.toolCalls = context.getBean(SwitchableToolCallRepository.class);
      this.questions = context.getBean(SwitchableQuestionCommands.class);
      this.tasks = context.getBean(SwitchableTaskCommands.class);
      reset();
    }

    void reset() {
      clearAll();
      seedRows();
      configureModel();
      llm.clear();
      audit.reset();
      toolCalls.reset();
      questions.reset();
      tasks.reset();
    }

    CurrentUser actor(long userId) {
      return currentUsers.requireActive(userId);
    }

    long startRun(String tool, String argumentsJson) {
      return startRun(tool, argumentsJson, null);
    }

    long startRun(String tool, String argumentsJson, String finalText) {
      CurrentUser owner = actor(USER_MAIN);
      AgentViews.Session session = chatService.createSession(owner, "生产链路测试", List.of(),
          "req_test_session");
      llm.enqueueToolCall("call_prod", tool, argumentsJson);
      if (finalText != null) {
        llm.enqueueText(finalText);
      }
      AgentViews.RunCreated created = chatService.createRun(owner, session.id(), "执行工具",
          List.of(new com.astra.agent.session.AgentContextRef(
              com.astra.agent.session.AgentContextRefType.EVENT, 2),
              new com.astra.agent.session.AgentContextRef(
                  com.astra.agent.session.AgentContextRefType.MESSAGE, 803)), null, "req_test_run");
      return created.runId();
    }

    String questionArguments() {
      return "{\"eventId\":2,\"title\":\"空调保修\",\"questionText\":\"压缩机是否在保修期内？\","
          + "\"assigneeId\":8,\"sourceMessageIds\":[803]}";
    }

    String taskArguments() {
      return "{\"eventId\":2,\"text\":\"联系厂家更换压缩机\",\"ownerId\":11,"
          + "\"dueText\":\"2026-12-31\",\"sourceMessageIds\":[803]}";
    }

    long toolCallId(long runId) {
      Long id = jdbc.queryForObject("SELECT id FROM agent_tool_call WHERE run_id = ? "
          + "ORDER BY id DESC LIMIT 1", Long.class, runId);
      assertThat(id).isNotNull();
      return id;
    }

    long approvalId(long runId) {
      Long id = jdbc.queryForObject("SELECT a.id FROM agent_tool_approval a "
          + "JOIN agent_tool_call c ON c.id = a.tool_call_id WHERE c.run_id = ? "
          + "ORDER BY a.id DESC LIMIT 1", Long.class, runId);
      assertThat(id).isNotNull();
      return id;
    }

    String runStatus(long runId) {
      return jdbc.queryForObject("SELECT run_status FROM agent_run WHERE id = ?",
          String.class, runId);
    }

    String toolStatus(long runId) {
      return jdbc.queryForObject("SELECT call_status FROM agent_tool_call WHERE run_id = ? "
          + "ORDER BY id DESC LIMIT 1", String.class, runId);
    }

    String approvalDecision(long approvalId) {
      return jdbc.queryForObject("SELECT decision FROM agent_tool_approval WHERE id = ?",
          String.class, approvalId);
    }

    int count(String table) {
      Integer value = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
      return value == null ? 0 : value;
    }

    int auditCount(AuditAction action, String result) {
      Integer value = jdbc.queryForObject(
          "SELECT COUNT(*) FROM audit_log WHERE action_type = ? AND result = ?",
          Integer.class, action.name(), result);
      return value == null ? 0 : value;
    }

    int traceCount(long runId, String type) {
      Integer value = jdbc.queryForObject(
          "SELECT COUNT(*) FROM agent_trace_event WHERE run_id = ? AND trace_type = ?",
          Integer.class, runId, type);
      return value == null ? 0 : value;
    }

    int traceCount(long runId) {
      Integer value = jdbc.queryForObject(
          "SELECT COUNT(*) FROM agent_trace_event WHERE run_id = ?", Integer.class, runId);
      return value == null ? 0 : value;
    }

    String tracePayload(long runId, String type, String field) {
      return jdbc.queryForObject("SELECT payload->>'$." + field + "' FROM agent_trace_event "
          + "WHERE run_id = ? AND trace_type = ? ORDER BY seq DESC LIMIT 1",
          String.class, runId, type);
    }

    void setUserStatus(long userId, String status) {
      jdbc.update("UPDATE iam_user SET status = ? WHERE id = ?", status, userId);
    }

    void setUserRole(long userId, String role) {
      jdbc.update("UPDATE iam_user SET role = ? WHERE id = ?", role, userId);
    }

    private void configureModel() {
      CurrentUser admin = currentUsers.requireActive(USER_ADMIN);
      modelConfig.update(admin, new ModelConfigService.UpdateCommand(
          "https://stub.invalid/v1", "stub-model", "sk-test-stub-key", 0.3, 2048, 55),
          "req_model_config");
    }

    private void clearAll() {
      jdbc.execute("SET FOREIGN_KEY_CHECKS = 0");
      for (String table : List.of(
          "agent_trace_event", "agent_tool_approval", "agent_tool_call", "agent_run",
          "agent_message", "agent_session", "agent_skill", "agent_model_config",
          "wb_personal_todo", "wb_task_source_message", "wb_task",
          "wb_question_reply", "wb_question_source_message", "wb_question_thread",
          "wb_event_evidence", "wb_event", "audit_log",
          "chat_message_dedupe", "chat_message_mention", "chat_message",
          "chat_conversation_member", "chat_conversation", "iam_user", "iam_department")) {
        jdbc.execute("TRUNCATE TABLE " + table);
      }
      jdbc.execute("SET FOREIGN_KEY_CHECKS = 1");
    }

    private void seedRows() {
      jdbc.update("INSERT INTO iam_department (id, name, sort_order) VALUES "
          + "(1, '云网运营部', 1), (2, '网络监控中心', 2), (3, '传输维护中心', 3), "
          + "(6, '平台运维', 6)");
      jdbc.update("INSERT INTO iam_user (id, account, password_hash, name, department_id, "
          + "position, role, status, leader_id, is_builtin) VALUES "
          + "(8, 'U008', 'hash', '张涛', 2, '监控工程师', 'OPS', 'ACTIVE', NULL, 0), "
          + "(9, 'U009', 'hash', '赵强', 3, '中心主任', 'MANAGER', 'ACTIVE', NULL, 0), "
          + "(11, 'U011', 'hash', '黄博', 3, '现场维护工程师', 'FRONTLINE', 'ACTIVE', NULL, 0), "
          + "(19, 'U019', 'hash', '吴斌', 2, '值班工程师', 'FRONTLINE', 'DISABLED', NULL, 0), "
          + "(20, 'U020', 'hash', '陈强', 2, '中心主任', 'MANAGER', 'ACTIVE', NULL, 0), "
          + "(21, 'SA01', 'hash', '系统管理员', 6, '平台运维', 'ADMIN', 'ACTIVE', NULL, 1)");
      jdbc.update("INSERT INTO chat_conversation (id, code, conversation_type, name) VALUES "
          + "(4, 'C004', 'GROUP', '传输维护协同群'), (6, 'C006', 'GROUP', '政企客户服务保障群')");
      jdbc.update("INSERT INTO chat_conversation_member (conversation_id, user_id) VALUES "
          + "(4, 8), (4, 11), (6, 9), (6, 20)");
      jdbc.update("INSERT INTO chat_message (id, code, conversation_id, sender_id, content, "
          + "sent_at, reply_to_message_id) VALUES "
          + "(803, 'MA000803', 4, 11, '高新现场，接续完成，交监控侧验证', "
          + "'2026-11-03 11:19:00', NULL), "
          + "(804, 'MA000804', 4, 8, '厂家反馈压缩机需更换，预计明天到场。', "
          + "'2026-11-03 11:20:00', NULL), "
          + "(900, 'MA000900', 6, 9, '其他组内部消息，不应泄露。', "
          + "'2026-11-03 11:30:00', NULL)");
      jdbc.update("INSERT INTO wb_event (id, code, title, state) VALUES "
          + "(2, 'YS-1102', '高新区产业园三条专线中断', '')");
      jdbc.update("INSERT INTO wb_event_evidence (id, event_id, message_id, summary, stage, "
          + "kind, use_type, sort_order) VALUES "
          + "(6, 2, 803, '现场接续完成，交监控侧验证。', '待复测', '进展或结果', 'NORMAL', 0)");
    }
  }

  /** Stub LLM used only in the test context; production business beans are real. */
  static final class StubLlm implements LlmClient {
    private java.util.function.Consumer<LlmRequest> onRequest = request -> {};
    private final Deque<Step> steps = new ArrayDeque<>();
    private final List<LlmRequest> requests = new ArrayList<>();

    synchronized void clear() {
      steps.clear();
      requests.clear();
    }

    synchronized int requestCount() {
      return requests.size();
    }

    synchronized void enqueueText(String... chunks) {
      List<LlmStreamEvent> events = new ArrayList<>();
      for (String chunk : chunks) {
        events.add(new LlmStreamEvent.TextDelta(chunk));
      }
      events.add(new LlmStreamEvent.Completed("stop"));
      steps.add(new Step(events));
    }

    synchronized void enqueueToolCall(String id, String name, String argumentsJson) {
      int mid = argumentsJson.length() / 2;
      List<LlmStreamEvent> events = new ArrayList<>();
      events.add(new LlmStreamEvent.ToolCallDelta(0, id, name, argumentsJson.substring(0, mid)));
      events.add(new LlmStreamEvent.ToolCallDelta(0, null, null, argumentsJson.substring(mid)));
      events.add(new LlmStreamEvent.Completed("tool_calls"));
      steps.add(new Step(events));
    }

    @Override
    public synchronized LlmStream stream(LlmConnection connection, LlmRequest request) {
      requests.add(request);
      onRequest.accept(request);
      Step selected = steps.isEmpty()
          ? new Step(List.of(new LlmStreamEvent.Completed("stop"))) : steps.poll();
      Iterator<LlmStreamEvent> iterator = selected.events().iterator();
      return new LlmStream() {
        @Override
        public LlmStreamEvent nextEvent() {
          return iterator.hasNext() ? iterator.next() : null;
        }

        @Override
        public void close() {
          // no-op
        }
      };
    }

    private record Step(List<LlmStreamEvent> events) {}
  }

  /** Delegates to the real production AuditServiceImpl, then optionally fails once per flag. */
  static final class SwitchableAuditService implements AuditService {
    private final AuditServiceImpl delegate;
    Runnable afterApproval;
    final AtomicInteger failToolExecutedRemaining = new AtomicInteger();
    final AtomicInteger failToolRejectedRemaining = new AtomicInteger();

    SwitchableAuditService(AuditServiceImpl delegate) {
      this.delegate = delegate;
    }

    AuditServiceImpl delegate() {
      return delegate;
    }

    void reset() {
      failToolExecutedRemaining.set(0);
      failToolRejectedRemaining.set(0);
    }

    @Override
    public void append(CurrentUser actor, Entry entry) {
      delegate.append(actor, entry);
      if (entry.actionType() == AuditAction.AGENT_TOOL_APPROVED && afterApproval != null) {
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
            new org.springframework.transaction.support.TransactionSynchronization() {
              @Override public void afterCommit() { afterApproval.run(); }
            });
      }
      if (entry.actionType() == AuditAction.AGENT_TOOL_EXECUTED
          && failToolExecutedRemaining.get() > 0
          && failToolExecutedRemaining.getAndDecrement() > 0) {
        throw new IllegalStateException("injected execution audit failure");
      }
      if (entry.actionType() == AuditAction.AGENT_TOOL_REJECTED
          && failToolRejectedRemaining.get() > 0
          && failToolRejectedRemaining.getAndDecrement() > 0) {
        throw new IllegalStateException("injected rejection audit failure");
      }
    }
  }

  /** Delegates to the real production ToolCallRepositoryImpl; fails SUCCEEDED update when flagged. */
  static final class SwitchableToolCallRepository implements ToolCallRepository {
    private final ToolCallRepositoryImpl delegate;
    final AtomicInteger failSuccessUpdateRemaining = new AtomicInteger();

    SwitchableToolCallRepository(ToolCallRepositoryImpl delegate) {
      this.delegate = delegate;
    }

    void reset() {
      failSuccessUpdateRemaining.set(0);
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
    public java.util.List<ToolCall> findByRunId(long runId) {
      return delegate.findByRunId(runId);
    }

    @Override
    public boolean updateIfStatus(ToolCall call, ToolCallStatus expected) {
      if (call.status() == ToolCallStatus.SUCCEEDED
          && failSuccessUpdateRemaining.get() > 0
          && failSuccessUpdateRemaining.getAndDecrement() > 0) {
        return false;
      }
      return delegate.updateIfStatus(call, expected);
    }

    @Override
    public void deleteByRunId(long runId) {
      delegate.deleteByRunId(runId);
    }
  }

  /** Delegates to the real production QuestionCommandServiceImpl, then optionally fails. */
  static final class SwitchableQuestionCommands implements QuestionCommandService {
    private final QuestionCommandServiceImpl delegate;
    final AtomicInteger failAfterCreateRemaining = new AtomicInteger();

    SwitchableQuestionCommands(QuestionCommandServiceImpl delegate) {
      this.delegate = delegate;
    }

    void reset() {
      failAfterCreateRemaining.set(0);
    }

    QuestionCommandServiceImpl delegate() {
      return delegate;
    }

    @Override
    public WorkbenchQueryService.Question create(CurrentUser actor, Create command) {
      WorkbenchQueryService.Question created = delegate.create(actor, command);
      if (failAfterCreateRemaining.get() > 0
          && failAfterCreateRemaining.getAndDecrement() > 0) {
        throw new IllegalStateException("injected workbench question failure");
      }
      return created;
    }
  }

  /** Delegates to the real production TaskCommandServiceImpl, then optionally fails. */
  static final class SwitchableTaskCommands implements TaskCommandService {
    private final TaskCommandServiceImpl delegate;
    final AtomicInteger failAfterCreateRemaining = new AtomicInteger();

    SwitchableTaskCommands(TaskCommandServiceImpl delegate) {
      this.delegate = delegate;
    }

    void reset() {
      failAfterCreateRemaining.set(0);
    }

    TaskCommandServiceImpl delegate() {
      return delegate;
    }

    @Override
    public WorkbenchQueryService.Task create(CurrentUser actor, Create command) {
      WorkbenchQueryService.Task created = delegate.create(actor, command);
      if (failAfterCreateRemaining.get() > 0
          && failAfterCreateRemaining.getAndDecrement() > 0) {
        throw new IllegalStateException("injected workbench task failure");
      }
      return created;
    }
  }

  @Configuration
  @EnableTransactionManagement(proxyTargetClass = true)
  @EnableConfigurationProperties(AgentProperties.class)
  @MapperScan(basePackages = {"com.astra.agent", "com.astra.core", "com.astra.workbench"},
      annotationClass = Mapper.class)
  @ComponentScan(
      basePackages = {
          "com.astra.agent.approval", "com.astra.agent.model", "com.astra.agent.run",
          "com.astra.agent.runtime", "com.astra.agent.session", "com.astra.agent.skill",
          "com.astra.agent.support", "com.astra.agent.tool"
      },
      excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE,
          classes = OpenAiLlmClient.class))
  @Import({
      AuditServiceImpl.class, CurrentUserServiceImpl.class, IdentityAccessService.class,
      UserViewAssembler.class, DirectoryService.class, ChatMembershipService.class,
      ConversationQueryImpl.class, MessageAssembler.class, MessageQueryImpl.class,
      MyBatisWorkbenchStore.class, WorkbenchReadModel.class, WorkbenchQueryServiceImpl.class,
      QuestionCommandServiceImpl.class, TaskCommandServiceImpl.class
  })
  static class ProductionBeans {
    @Bean
    ObjectMapper objectMapper() {
      return AgentJson.defaultMapper();
    }

    @Bean
    Clock clock() {
      return Clock.system(AgentTime.ZONE);
    }

    @Bean(name = "agentRunExecutor")
    Executor agentRunExecutor() {
      return Runnable::run;
    }

    @Bean
    StubLlm llmClient() {
      return new StubLlm();
    }

    @Bean
    @Primary
    SwitchableAuditService auditService(AuditServiceImpl delegate) {
      return new SwitchableAuditService(delegate);
    }

    @Bean
    @Primary
    SwitchableToolCallRepository toolCallRepository(ToolCallRepositoryImpl delegate) {
      return new SwitchableToolCallRepository(delegate);
    }

    @Bean
    @Primary
    SwitchableQuestionCommands questionCommandService(QuestionCommandServiceImpl delegate) {
      return new SwitchableQuestionCommands(delegate);
    }

    @Bean
    @Primary
    SwitchableTaskCommands taskCommandService(TaskCommandServiceImpl delegate) {
      return new SwitchableTaskCommands(delegate);
    }
  }
}
