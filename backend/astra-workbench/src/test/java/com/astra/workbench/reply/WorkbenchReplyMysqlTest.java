package com.astra.workbench.reply;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.MessageCommand;
import com.astra.workbench.WorkbenchTestApplication;
import com.astra.workbench.web.dto.WorkbenchDtos;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;

/**
 * Real MySQL/Spring transaction regressions for workbench reply orchestration.
 *
 * <p>The Core send in the four-request tests runs through the production
 * {@link MessageCommand} implementation in a REQUIRES_NEW transaction and holds later requests
 * until the first workbench transaction commits. That reproduces Core #67's current-read replay
 * and conversation-lock lifetime while keeping this module independently testable before Core
 * merges. Ordinary replay, permission and rollback tests call Core in the caller's transaction.</p>
 */
@SpringBootTest(classes = WorkbenchTestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(WorkbenchReplyMysqlTest.ControlledBeans.class)
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
class WorkbenchReplyMysqlTest {
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
        .withDatabaseName("astra_workbench_test");
    private static volatile boolean mysqlStarted;

    private static final CurrentUser U008 = new CurrentUser(8, CurrentUser.Role.OPS, "U008",
        "张涛", 2, CurrentUser.AccountStatus.ACTIVE);
    private static final CurrentUser U001 = new CurrentUser(1, CurrentUser.Role.MANAGER, "U001",
        "张伟", 1, CurrentUser.AccountStatus.ACTIVE);
    private static final CurrentUser U019 = new CurrentUser(19, CurrentUser.Role.FRONTLINE, "U019",
        "吴斌", 3, CurrentUser.AccountStatus.DISABLED);
    private static final CurrentUser SA01 = new CurrentUser(21, CurrentUser.Role.ADMIN, "SA01",
        "系统管理员", 6, CurrentUser.AccountStatus.ACTIVE);

    @Autowired WorkbenchReplyService replyService;
    @Autowired ReplyReplayControl replayControl;
    @Autowired AuditControl auditControl;
    @Autowired JdbcTemplate jdbc;

    @BeforeAll
    static void startMysql() {
        if (!mysqlStarted) {
            MYSQL.start();
            mysqlStarted = true;
        }
    }

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl()
            + (MYSQL.getJdbcUrl().contains("?") ? "&" : "?") + "serverTimezone=Asia/Shanghai");
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "16");
        registry.add("spring.flyway.locations",
            () -> "filesystem:../astra-app/src/main/resources/db/migration");
        registry.add("astra.jwt.secret",
            () -> "workbench-test-only-jwt-secret-0123456789abcdef0123456789");
    }

    @BeforeEach
    void resetAndSeed() {
        replayControl.reset();
        auditControl.reset();
        cleanDatabase();
        seedFixture();
    }

    @AfterEach
    void cleanControls() {
        replayControl.reset();
        auditControl.reset();
    }

    @Test
    void fourConcurrentKeyedRepliesOnQuestionAllSucceedAndWriteOnce() throws Exception {
        assertDefaultIsolation();
        replayControl.enableCommitBarrier(4);
        String content = "绑定问题同参四并发-有键";
        WorkbenchDtos.ReplyRequest request = new WorkbenchDtos.ReplyRequest(
            3L, 20L, content, null, List.of());

        List<Attempt> attempts = concurrently(4,
            i -> replyService.reply(U008, request, "concurrent-keyed-20", "req-" + i));
        List<WorkbenchDtos.ReplyResultDto> results = requireAllSucceeded(attempts);

        assertBoundQuestionResults(results, content, 1);
    }

    @Test
    void fourConcurrentKeylessRepliesOnQuestionAllSucceedAndWriteOnce() throws Exception {
        assertDefaultIsolation();
        replayControl.enableCommitBarrier(4);
        String content = "绑定问题同参四并发-无键";
        WorkbenchDtos.ReplyRequest request = new WorkbenchDtos.ReplyRequest(
            3L, 20L, content, null, List.of());

        List<Attempt> attempts = concurrently(4,
            i -> replyService.reply(U008, request, null, "req-" + i));
        List<WorkbenchDtos.ReplyResultDto> results = requireAllSucceeded(attempts);

        assertBoundQuestionResults(results, content, 1);
    }

    @Test
    void fourConcurrentRepliesWithoutQuestionStillSucceedAndWriteOnce() throws Exception {
        assertDefaultIsolation();
        replayControl.enableCommitBarrier(4);
        String content = "普通工作台回复同参四并发";
        WorkbenchDtos.ReplyRequest request = new WorkbenchDtos.ReplyRequest(
            3L, null, content, null, List.of());

        List<Attempt> attempts = concurrently(4,
            i -> replyService.reply(U008, request, "concurrent-keyed-plain", "req-" + i));
        List<WorkbenchDtos.ReplyResultDto> results = requireAllSucceeded(attempts);

        assertSingleMessageAndAudit(results, content, 0);
        assertThat(results).allSatisfy(result -> assertThat(result.question()).isNull());
        assertThat(questionStatus(20)).isEqualTo("OPEN");
    }

    @Test
    void concurrentRequestsWithSameKeyAndDifferentContentStayConflicts() throws Exception {
        assertDefaultIsolation();
        replayControl.enableCommitBarrier(4);

        List<Attempt> attempts = concurrently(4, i -> replyService.reply(U008,
            new WorkbenchDtos.ReplyRequest(3L, 20L, "同键异参-" + i, null, List.of()),
            "concurrent-conflict", "req-" + i));

        assertThat(attempts.stream().filter(attempt -> attempt.error() == null)).hasSize(1);
        assertThat(attempts.stream().filter(attempt -> attempt.error() != null))
            .allSatisfy(attempt -> assertThat(attempt.error())
                .isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.code()).isEqualTo(ErrorCode.CONFLICT)));
        assertThat(count("chat_message")).isEqualTo(4);
        assertThat(count("chat_message_dedupe")).isEqualTo(1);
        assertThat(count("wb_question_reply")).isEqualTo(1);
        assertThat(countAudit("MESSAGE_SENT")).isEqualTo(1);
        assertThat(countAudit("WORKBENCH_REPLY_SENT")).isEqualTo(1);
        assertThat(questionStatus(20)).isEqualTo("REPLIED");
    }

    @Test
    void sequentialReplayUsesRealCoreAndReturnsOneMessageBindingAndStatus() {
        assertDefaultIsolation();
        WorkbenchDtos.ReplyRequest request = new WorkbenchDtos.ReplyRequest(
            3L, 20L, "顺序重放真实链路", null, List.of());

        WorkbenchDtos.ReplyResultDto first = replyService.reply(
            U008, request, "sequential-real-key", "req-first");
        WorkbenchDtos.ReplyResultDto replay = replyService.reply(
            U008, request, "sequential-real-key", "req-replay");

        assertThat(first.deduplicated()).isFalse();
        assertThat(replay.deduplicated()).isTrue();
        assertThat(replay.message().id()).isEqualTo(first.message().id());
        assertThat(replay.question().id()).isEqualTo(20L);
        assertThat(replay.question().status()).isEqualTo("REPLIED");
        assertThat(count("chat_message")).isEqualTo(4);
        assertThat(count("chat_message_dedupe")).isEqualTo(1);
        assertThat(count("wb_question_reply")).isEqualTo(1);
        assertThat(countAudit("MESSAGE_SENT")).isEqualTo(1);
        assertThat(countAudit("WORKBENCH_REPLY_SENT")).isEqualTo(1);
        assertThat(questionStatus(20)).isEqualTo("REPLIED");
    }

    @Test
    void permissionFailuresDoNotWriteMessagesBindingsStatusOrAudit() {
        assertPermissionFailure(U001, new WorkbenchDtos.ReplyRequest(
            3L, 20L, "非成员发送", null, List.of()), ErrorCode.NOT_FOUND);
        assertPermissionFailure(SA01, new WorkbenchDtos.ReplyRequest(
            3L, 20L, "管理员发送", null, List.of()), ErrorCode.FORBIDDEN);
        assertPermissionFailure(U019, new WorkbenchDtos.ReplyRequest(
            3L, 20L, "停用账号发送", null, List.of()), ErrorCode.FORBIDDEN);
        assertPermissionFailure(U008, new WorkbenchDtos.ReplyRequest(
            3L, 23L, "隐藏问题", null, List.of()), ErrorCode.NOT_FOUND);
    }

    @Test
    void auditFailureRollsBackMessageDedupeReplyStatusAndAudit() {
        auditControl.failOn(AuditAction.WORKBENCH_REPLY_SENT);
        WorkbenchDtos.ReplyRequest request = new WorkbenchDtos.ReplyRequest(
            3L, 20L, "审计失败必须原子回滚", null, List.of());

        assertThatThrownBy(() -> replyService.reply(
            U008, request, "mysql-rollback-key", "req-rollback"))
            .isInstanceOf(IllegalStateException.class);

        assertThat(count("chat_message")).isEqualTo(3);
        assertThat(count("chat_message_dedupe")).isZero();
        assertThat(count("wb_question_reply")).isZero();
        assertThat(count("audit_log")).isZero();
        assertThat(countAudit("MESSAGE_SENT")).isZero();
        assertThat(countAudit("WORKBENCH_REPLY_SENT")).isZero();
        assertThat(questionStatus(20)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject(
            "SELECT last_message_at FROM chat_conversation WHERE id = 3", Timestamp.class))
            .isNull();

        auditControl.reset();
        WorkbenchDtos.ReplyResultDto retried = replyService.reply(
            U008, request, "mysql-rollback-key", "req-retry");
        assertThat(retried.deduplicated()).isFalse();
        assertThat(retried.question().status()).isEqualTo("REPLIED");
        assertThat(count("chat_message")).isEqualTo(4);
        assertThat(count("chat_message_dedupe")).isEqualTo(1);
        assertThat(count("wb_question_reply")).isEqualTo(1);
        assertThat(count("audit_log")).isEqualTo(2);
        assertThat(countAudit("MESSAGE_SENT")).isEqualTo(1);
        assertThat(countAudit("WORKBENCH_REPLY_SENT")).isEqualTo(1);
        assertThat(questionStatus(20)).isEqualTo("REPLIED");
    }

    private void assertBoundQuestionResults(List<WorkbenchDtos.ReplyResultDto> results,
                                            String content, long expectedReplies) {
        assertThat(results).hasSize(4);
        assertThat(results).allSatisfy(result -> {
            assertThat(result.message().id()).isEqualTo(results.get(0).message().id());
            assertThat(result.question()).isNotNull();
            assertThat(result.question().id()).isEqualTo(20L);
            assertThat(result.question().status()).isEqualTo("REPLIED");
        });
        assertSingleMessageAndAudit(results, content, expectedReplies);
        assertThat(questionStatus(20)).isEqualTo("REPLIED");
        assertThat(jdbc.queryForObject(
            "SELECT message_id FROM wb_question_reply WHERE question_id = 20", Long.class))
            .isEqualTo(results.get(0).message().id());
    }

    private void assertSingleMessageAndAudit(List<WorkbenchDtos.ReplyResultDto> results,
                                             String content, long expectedReplies) {
        assertThat(results).filteredOn(result -> !result.deduplicated()).hasSize(1);
        assertThat(count("chat_message")).isEqualTo(4);
        assertThat(count("chat_message_dedupe")).isEqualTo(1);
        assertThat(count("wb_question_reply")).isEqualTo(expectedReplies);
        assertThat(countAudit("MESSAGE_SENT")).isEqualTo(1);
        assertThat(countAudit("WORKBENCH_REPLY_SENT")).isEqualTo(1);
        assertThat(count("audit_log")).isEqualTo(2);
        assertThat(jdbc.queryForObject(
            "SELECT content FROM chat_message WHERE id = ?", String.class,
            results.get(0).message().id())).isEqualTo(content);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM wb_question_reply WHERE message_id = ?", Long.class,
            results.get(0).message().id())).isEqualTo(expectedReplies);
    }

    private void assertPermissionFailure(CurrentUser actor, WorkbenchDtos.ReplyRequest request,
                                         ErrorCode expected) {
        DbCounts before = counts();
        assertThatThrownBy(() -> replyService.reply(actor, request, null, "req-permission"))
            .isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.code()).isEqualTo(expected));
        assertThat(counts()).isEqualTo(before);
        assertThat(questionStatus(20)).isEqualTo("OPEN");
        assertThat(questionStatus(23)).isEqualTo("OPEN");
    }

    private void assertDefaultIsolation() {
        assertThat(jdbc.queryForObject("SELECT @@transaction_isolation", String.class))
            .isEqualTo("REPEATABLE-READ");
    }

    private List<Attempt> concurrently(int participants, IntFunction<WorkbenchDtos.ReplyResultDto> call)
        throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(participants);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Attempt>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < participants; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        return new Attempt(call.apply(index), null);
                    } catch (BusinessException error) {
                        return new Attempt(null, error);
                    }
                }));
            }
            start.countDown();
            List<Attempt> results = new ArrayList<>();
            for (Future<Attempt> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private List<WorkbenchDtos.ReplyResultDto> requireAllSucceeded(List<Attempt> attempts) {
        for (Attempt attempt : attempts) {
            if (attempt.error() != null) {
                throw new AssertionError("Expected a successful reply", attempt.error());
            }
        }
        return attempts.stream().map(Attempt::result).toList();
    }

    private DbCounts counts() {
        return new DbCounts(count("chat_message"), count("chat_message_dedupe"),
            count("wb_question_reply"), count("audit_log"),
            countAudit("MESSAGE_SENT"), countAudit("WORKBENCH_REPLY_SENT"));
    }

    private long count(String table) {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return value == null ? 0L : value;
    }

    private long countAudit(String action) {
        Long value = jdbc.queryForObject(
            "SELECT COUNT(*) FROM audit_log WHERE action_type = ?", Long.class, action);
        return value == null ? 0L : value;
    }

    private String questionStatus(long questionId) {
        return jdbc.queryForObject(
            "SELECT status FROM wb_question_thread WHERE id = ?", String.class, questionId);
    }

    private void cleanDatabase() {
        jdbc.update("DELETE FROM wb_question_reply");
        jdbc.update("DELETE FROM wb_question_source_message");
        jdbc.update("DELETE FROM wb_question_thread");
        jdbc.update("DELETE FROM wb_task_source_message");
        jdbc.update("DELETE FROM wb_task");
        jdbc.update("DELETE FROM wb_personal_todo");
        jdbc.update("DELETE FROM wb_event_evidence");
        jdbc.update("DELETE FROM wb_event");
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM chat_message_dedupe");
        jdbc.update("DELETE FROM chat_message_mention");
        jdbc.update("DELETE FROM chat_message");
        jdbc.update("DELETE FROM chat_conversation_member");
        jdbc.update("DELETE FROM chat_conversation");
        jdbc.update("DELETE FROM iam_user");
        jdbc.update("DELETE FROM iam_department");
    }

    private void seedFixture() {
        jdbc.update("INSERT INTO iam_department (id, name, sort_order) VALUES (?, ?, ?)",
            1L, "云网运营部", 1);
        jdbc.update("INSERT INTO iam_department (id, name, sort_order) VALUES (?, ?, ?)",
            2L, "网络监控中心", 2);
        jdbc.update("INSERT INTO iam_department (id, name, sort_order) VALUES (?, ?, ?)",
            3L, "传输维护中心", 3);
        jdbc.update("INSERT INTO iam_department (id, name, sort_order) VALUES (?, ?, ?)",
            6L, "平台运维", 6);

        insertUser(1L, "U001", "张伟", 1L, "MANAGER", "ACTIVE", null, false);
        insertUser(2L, "U002", "李敏", 2L, "OPS", "ACTIVE", 1L, false);
        insertUser(11L, "U011", "黄博", 3L, "FRONTLINE", "ACTIVE", 2L, false);
        insertUser(8L, "U008", "张涛", 2L, "OPS", "ACTIVE", 2L, false);
        insertUser(19L, "U019", "吴斌", 3L, "FRONTLINE", "DISABLED", 2L, false);
        insertUser(21L, "SA01", "系统管理员", 6L, "ADMIN", "ACTIVE", null, true);

        insertConversation(3L, "C003", "网络运行监控群");
        insertConversation(4L, "C004", "传输维护协同群");
        insertConversation(6L, "C006", "政企客户服务保障群");
        insertMember(3L, 2L);
        insertMember(3L, 8L);
        insertMember(3L, 11L);
        insertMember(4L, 2L);
        insertMember(4L, 8L);
        insertMember(4L, 11L);
        insertMember(6L, 2L);
        insertMember(6L, 11L);

        insertMessage(803L, "MA000803", 4L, 11L,
            "高新现场，接续完成，交监控侧验证", "2026-11-03T11:19:00");
        insertMessage(814L, "MA000814", 4L, 2L,
            "监控侧确认接续后正常，三条专线均通过复测", "2026-11-03T11:28:00");
        insertMessage(189L, "MA000189", 6L, 11L,
            "客户服务，客户联系人那边谁方便联系", "2026-11-01T14:32:55");

        jdbc.update("INSERT INTO wb_event (id, code, title, state) VALUES (?, ?, ?, ?)",
            2L, "YS-1102", "高新区产业园三条专线中断", "");
        jdbc.update("INSERT INTO wb_event_evidence "
                + "(id, event_id, message_id, summary, stage, kind, use_type, sort_order) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            1L, 2L, 803L, "现场接续完成，交监控侧验证，仍待复测。", "待复测", "进展或结果",
            "NORMAL", 0);
        insertQuestion(20L, "Q-101", 2L, "三条专线复测是否完成", "客户在等，三条都复测了吗？",
            11L, "2026-11-03T11:19:00", 4L, 803L, 8L, "OPEN");
        insertQuestion(23L, "Q-104", 2L, "客户联系人谁方便联系", "客户联系人谁方便联系",
            11L, "2026-11-01T14:32:55", 6L, 189L, 8L, "OPEN");
        jdbc.update("INSERT INTO wb_question_source_message "
                + "(id, question_id, message_id, sort_order) VALUES (?, ?, ?, ?)",
            1L, 20L, 803L, 0);
        jdbc.update("INSERT INTO wb_question_source_message "
                + "(id, question_id, message_id, sort_order) VALUES (?, ?, ?, ?)",
            2L, 20L, 814L, 1);
        jdbc.update("INSERT INTO wb_question_source_message "
                + "(id, question_id, message_id, sort_order) VALUES (?, ?, ?, ?)",
            3L, 23L, 189L, 0);
    }

    private void insertUser(long id, String account, String name, long departmentId, String role,
                            String status, Long leaderId, boolean builtin) {
        jdbc.update("INSERT INTO iam_user (id, account, password_hash, name, department_id, "
                + "position, role, status, leader_id, is_builtin) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            id, account, "test-only-password-hash", name, departmentId, "", role, status,
            leaderId, builtin ? 1 : 0);
    }

    private void insertConversation(long id, String code, String name) {
        jdbc.update("INSERT INTO chat_conversation "
                + "(id, code, conversation_type, name, direct_key, created_by) VALUES (?, ?, ?, ?, ?, ?)",
            id, code, "GROUP", name, null, null);
    }

    private void insertMember(long conversationId, long userId) {
        jdbc.update("INSERT INTO chat_conversation_member (conversation_id, user_id, joined_at) "
                + "VALUES (?, ?, ?)", conversationId, userId, Timestamp.valueOf("2026-11-01 08:00:00"));
    }

    private void insertMessage(long id, String code, long conversationId, long senderId,
                               String content, String sentAt) {
        jdbc.update("INSERT INTO chat_message "
                + "(id, code, conversation_id, sender_id, content, sent_at, reply_to_message_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
            id, code, conversationId, senderId, content,
            Timestamp.valueOf(LocalDateTime.parse(sentAt)), null);
    }

    private void insertQuestion(long id, String code, long eventId, String title, String text,
                                long askedBy, String askedAt, long sourceConversationId,
                                long anchorMessageId, long assigneeId, String status) {
        Timestamp time = Timestamp.valueOf(LocalDateTime.parse(askedAt));
        jdbc.update("INSERT INTO wb_question_thread "
                + "(id, code, event_id, title, question_text, asked_by, asked_at, "
                + "source_conversation_id, anchor_message_id, assignee_id, status, kind, topic, "
                + "department_id, verify_summary, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            id, code, eventId, title, text, askedBy, time, sourceConversationId, anchorMessageId,
            assigneeId, status, "咨询", "", 3L, "", time, time);
    }

    record Attempt(WorkbenchDtos.ReplyResultDto result, Throwable error) {
    }

    record DbCounts(long messages, long dedupes, long replies, long audits,
                    long messageAudits, long workbenchAudits) {
    }

    /** Holds later replay callers until the winning workbench outer transaction commits. */
    static final class ReplyReplayControl {
        private final Object monitor = new Object();
        private CountDownLatch startBarrier;
        private CountDownLatch winnerCommitted;
        private boolean winnerClaimed;

        void enableCommitBarrier(int participants) {
            synchronized (monitor) {
                startBarrier = new CountDownLatch(participants);
                winnerCommitted = new CountDownLatch(1);
                winnerClaimed = false;
            }
        }

        boolean enabled() {
            synchronized (monitor) {
                return startBarrier != null;
            }
        }

        void arriveAndAwaitStart() {
            CountDownLatch barrier;
            synchronized (monitor) {
                barrier = startBarrier;
            }
            if (barrier == null) {
                return;
            }
            barrier.countDown();
            try {
                if (!barrier.await(30, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("并发请求未能在事务快照建立后集合");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(error);
            }
        }

        boolean claimWinnerAndRegisterRelease() {
            synchronized (monitor) {
                if (winnerClaimed) {
                    return false;
                }
                winnerClaimed = true;
                CountDownLatch release = winnerCommitted;
                if (TransactionSynchronizationManager.isSynchronizationActive()) {
                    TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization() {
                            @Override
                            public void afterCompletion(int status) {
                                release.countDown();
                            }
                        });
                } else {
                    release.countDown();
                }
                return true;
            }
        }

        void awaitWinnerCommit() {
            CountDownLatch release;
            synchronized (monitor) {
                release = winnerCommitted;
            }
            try {
                if (release == null || !release.await(30, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("等待首个工作台事务提交超时");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(error);
            }
        }

        void reset() {
            synchronized (monitor) {
                startBarrier = null;
                winnerCommitted = null;
                winnerClaimed = false;
            }
        }
    }

    static final class AuditControl {
        private final AtomicReference<AuditAction> failingAction = new AtomicReference<>();

        void failOn(AuditAction action) {
            failingAction.set(action);
        }

        boolean shouldFail(AuditService.Entry entry) {
            return entry != null && entry.actionType() == failingAction.get();
        }

        void reset() {
            failingAction.set(null);
        }
    }

    static final class ControlledMessageCommand implements MessageCommand {
        private final MessageCommand delegate;
        private final ReplyReplayControl control;
        private final TransactionTemplate requiresNew;

        ControlledMessageCommand(MessageCommand delegate, ReplyReplayControl control,
                                 PlatformTransactionManager transactionManager) {
            this.delegate = delegate;
            this.control = control;
            this.requiresNew = new TransactionTemplate(transactionManager);
            this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        }

        @Override
        public Result send(CurrentUser actor, Send command) {
            if (!control.enabled()) {
                return delegate.send(actor, command);
            }
            control.arriveAndAwaitStart();
            if (!control.claimWinnerAndRegisterRelease()) {
                control.awaitWinnerCommit();
            }
            Result result = requiresNew.execute(status -> delegate.send(actor, command));
            if (result == null) {
                throw new IllegalStateException("Core send returned no result");
            }
            return result;
        }
    }

    static final class ControlledAuditService implements AuditService {
        private final AuditService delegate;
        private final AuditControl control;

        ControlledAuditService(AuditService delegate, AuditControl control) {
            this.delegate = delegate;
            this.control = control;
        }

        @Override
        public void append(CurrentUser actor, Entry entry) {
            if (control.shouldFail(entry)) {
                throw new IllegalStateException("模拟工作台审计写入失败");
            }
            delegate.append(actor, entry);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ControlledBeans {
        @Bean
        ReplyReplayControl replyReplayControl() {
            return new ReplyReplayControl();
        }

        @Bean
        AuditControl auditControl() {
            return new AuditControl();
        }

        @Bean(name = "controlledAuditService")
        @Primary
        AuditService controlledAuditService(ApplicationContext context, AuditControl control) {
            AuditService real = null;
            for (String name : context.getBeanNamesForType(AuditService.class)) {
                if (!"controlledAuditService".equals(name)) {
                    real = context.getBean(name, AuditService.class);
                    break;
                }
            }
            if (real == null) {
                throw new IllegalStateException("找不到真实 AuditService Bean");
            }
            return new ControlledAuditService(real, control);
        }

        @Bean(name = "controlledMessageCommand")
        @Primary
        MessageCommand controlledMessageCommand(ApplicationContext context,
                                                ReplyReplayControl control,
                                                PlatformTransactionManager transactionManager) {
            MessageCommand real = null;
            for (String name : context.getBeanNamesForType(MessageCommand.class)) {
                if (!"controlledMessageCommand".equals(name)) {
                    real = context.getBean(name, MessageCommand.class);
                    break;
                }
            }
            if (real == null) {
                throw new IllegalStateException("找不到真实 MessageCommand Bean");
            }
            return new ControlledMessageCommand(real, control, transactionManager);
        }
    }
}
