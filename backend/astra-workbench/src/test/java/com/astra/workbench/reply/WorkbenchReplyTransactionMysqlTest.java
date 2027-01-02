package com.astra.workbench.reply;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.astra.common.security.CurrentUser;
import com.astra.workbench.WorkbenchTestApplication;
import com.astra.workbench.web.dto.WorkbenchDtos.ReplyRequest;
import com.astra.workbench.web.dto.WorkbenchDtos.ReplyResultDto;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Exercises concurrent production sends inside the workbench transaction with the default pool. */
@SpringBootTest(classes = WorkbenchTestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
@Testcontainers
class WorkbenchReplyTransactionMysqlTest {
    private static final long ROOM = 1L;
    private static final long SOURCE_MESSAGE = 1L;
    private static final long QUESTION = 20L;
    private static final long OTHER_QUESTION = 21L;
    private static final int USERS = 10;

    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
        .withDatabaseName("astra_workbench_tx_test")
        .withUrlParam("serverTimezone", "Asia/Shanghai");

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.flyway.locations",
            () -> "filesystem:../astra-app/src/main/resources/db/migration");
        registry.add("astra.jwt.secret",
            () -> "workbench-test-only-jwt-secret-0123456789abcdef0123456789");
    }

    @Autowired WorkbenchReplyService replyService;
    @Autowired HikariDataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void resetFixture() {
        jdbc.update("DELETE FROM wb_question_thread");
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM chat_message");
        jdbc.update("DELETE FROM chat_conversation");
        jdbc.update("DELETE FROM iam_user");
        jdbc.update("DELETE FROM iam_department");

        jdbc.update("INSERT INTO iam_department (id, name) VALUES (1, '回归测试部门')");
        jdbc.update("""
            INSERT INTO chat_conversation (id, code, conversation_type, name)
            VALUES (1, 'C001', 'GROUP', '并发测试群')
            """);
        for (int index = 0; index < USERS; index++) {
            CurrentUser user = actor(index);
            jdbc.update("""
                INSERT INTO iam_user (id, account, password_hash, name, department_id, role, status)
                VALUES (?, ?, 'test-only-password-hash', ?, 1, 'OPS', 'ACTIVE')
                """, user.userId(), user.account(), user.name());
            jdbc.update("INSERT INTO chat_conversation_member (conversation_id, user_id) VALUES (?, ?)",
                ROOM, user.userId());
        }
        jdbc.update("""
            INSERT INTO chat_message (id, code, conversation_id, sender_id, content, sent_at)
            VALUES (1, 'MA000001', 1, 1, '原始提问', '2026-11-01 08:00:00')
            """);
        for (long questionId : List.of(QUESTION, OTHER_QUESTION)) {
            jdbc.update("""
                INSERT INTO wb_question_thread
                    (id, code, title, question_text, asked_by, asked_at, source_conversation_id,
                     anchor_message_id, status)
                VALUES (?, ?, '并发测试问题', '请确认处理进度', 1, '2026-11-01 08:00:00', ?, ?, 'OPEN')
                """, questionId, "Q-" + questionId, ROOM, SOURCE_MESSAGE);
            jdbc.update("INSERT INTO wb_question_source_message (question_id, message_id) VALUES (?, ?)",
                questionId, SOURCE_MESSAGE);
        }
        assertThat(dataSource.getMaximumPoolSize()).isEqualTo(USERS);
        assertThat(dataSource.getConnectionTimeout()).isEqualTo(30_000L);
        assertThat(jdbc.queryForObject("SELECT @@transaction_isolation", String.class))
            .isEqualTo("REPEATABLE-READ");
    }

    @RepeatedTest(3)
    void tenMembersConcurrentlySendIndependentRepliesInTheSameRoom() throws Exception {
        assertIndependentReplies(null);
        assertThat(questionStatus(QUESTION)).isEqualTo("OPEN");
        assertThat(questionStatus(OTHER_QUESTION)).isEqualTo("OPEN");
    }

    @Test
    void tenMembersConcurrentlyBindIndependentRepliesToTheSameQuestion() throws Exception {
        assertIndependentReplies(QUESTION);
        assertThat(questionStatus(QUESTION)).isEqualTo("REPLIED");
        assertThat(questionStatus(OTHER_QUESTION)).isEqualTo("OPEN");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "same-key")
    void concurrentReplaysReturnTheOriginalMessageAndQuestion(String key) throws Exception {
        ReplyRequest request = request(QUESTION, "同一问题的重复答复");
        List<ReplyResultDto> results = concurrently(4, index ->
            replyService.reply(actor(0), request, key, "replay-" + index));
        assertThat(results).filteredOn(result -> !result.deduplicated()).hasSize(1);
        int winner = IntStream.range(0, results.size())
            .filter(index -> !results.get(index).deduplicated()).findFirst().orElseThrow();
        ReplyResultDto original = results.get(winner);
        assertThat(results).allSatisfy(result -> {
            assertThat(result.message().id()).isEqualTo(original.message().id());
            assertBoundQuestion(result);
        });
        assertCommitted(original, actor(0), request, "replay-" + winner);
        assertWriteCounts(1, 1);
        assertThat(questionStatus(QUESTION)).isEqualTo("REPLIED");
        assertThat(questionStatus(OTHER_QUESTION)).isEqualTo("OPEN");
    }

    @Test
    void failedWorkbenchAuditRollsBackTheCoreSendAndAllowsRetry() {
        ReplyRequest request = request(QUESTION, "审计失败后重试的答复");
        jdbc.execute("""
            ALTER TABLE audit_log ADD CONSTRAINT reject_workbench_reply_audit
                CHECK (action_type <> 'WORKBENCH_REPLY_SENT')
            """);
        try {
            assertThatThrownBy(() -> replyService.reply(actor(0), request, "rollback-key", "failed"))
                .isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("reject_workbench_reply_audit");
            assertWriteCounts(0, 0);
            assertThat(questionStatus(QUESTION)).isEqualTo("OPEN");
            assertThat(jdbc.queryForObject(
                "SELECT last_message_at FROM chat_conversation WHERE id = ?", Timestamp.class, ROOM))
                .isNull();
        } finally {
            jdbc.execute("ALTER TABLE audit_log DROP CHECK reject_workbench_reply_audit");
        }

        ReplyResultDto retry = replyService.reply(actor(0), request, "rollback-key", "retry");
        assertThat(retry.deduplicated()).isFalse();
        assertBoundQuestion(retry);
        assertCommitted(retry, actor(0), request, "retry");
        assertWriteCounts(1, 1);
        assertThat(questionStatus(QUESTION)).isEqualTo("REPLIED");
        assertThat(questionStatus(OTHER_QUESTION)).isEqualTo("OPEN");
    }

    private void assertIndependentReplies(Long questionId) throws Exception {
        List<ReplyResultDto> results = concurrently(USERS, index -> replyService.reply(actor(index),
            request(questionId, "独立答复-" + index), "key-" + index, "send-" + index));
        assertThat(results).extracting(result -> result.message().id()).doesNotHaveDuplicates();
        for (int index = 0; index < results.size(); index++) {
            ReplyResultDto result = results.get(index);
            assertThat(result.deduplicated()).isFalse();
            if (questionId == null) {
                assertThat(result.question()).isNull();
            } else {
                assertBoundQuestion(result);
            }
            assertCommitted(result, actor(index), request(questionId, "独立答复-" + index), "send-" + index);
        }
        assertWriteCounts(USERS, questionId == null ? 0 : USERS);
    }

    private List<ReplyResultDto> concurrently(int participants, IntFunction<ReplyResultDto> send)
        throws Exception {
        CyclicBarrier start = new CyclicBarrier(participants);
        List<Callable<ReplyResultDto>> requests = IntStream.range(0, participants)
            .mapToObj(index -> (Callable<ReplyResultDto>) () -> {
                start.await(10, TimeUnit.SECONDS);
                return send.apply(index);
            }).toList();
        ExecutorService workers = Executors.newFixedThreadPool(participants);
        try {
            long startedAt = System.nanoTime();
            List<Future<ReplyResultDto>> pending = workers.invokeAll(requests, 45, TimeUnit.SECONDS);
            List<ReplyResultDto> results = new ArrayList<>(participants);
            for (Future<ReplyResultDto> future : pending) {
                results.add(future.get());
            }
            assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt))
                .as("all requests completed before a default connection checkout would time out")
                .isLessThan(dataSource.getConnectionTimeout());
            return results;
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(15, TimeUnit.SECONDS))
                .as("request workers released their transactions").isTrue();
        }
    }

    private void assertBoundQuestion(ReplyResultDto result) {
        assertThat(result.question()).isNotNull();
        assertThat(result.question().id()).isEqualTo(QUESTION);
        assertThat(result.question().status()).isEqualTo("REPLIED");
    }

    private void assertCommitted(ReplyResultDto result, CurrentUser actor, ReplyRequest request,
                                 String requestId) {
        long messageId = result.message().id();
        assertThat(jdbc.query("""
            SELECT sender_id, conversation_id, content, code FROM chat_message WHERE id = ?
            """, (row, index) -> tuple(row.getLong("sender_id"), row.getLong("conversation_id"),
                row.getString("content"), row.getString("code")), messageId))
            .containsExactly(tuple(actor.userId(), ROOM, request.content(), result.message().code()));
        assertThat(jdbc.queryForObject("""
            SELECT COUNT(*) FROM chat_message_dedupe WHERE message_id = ? AND sender_id = ?
                AND conversation_id = ?
            """, Long.class, messageId, actor.userId(), ROOM)).isEqualTo(1L);
        if (request.questionId() != null) {
            assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM wb_question_reply WHERE message_id = ? AND question_id = ?
                    AND replied_by = ?
                """, Long.class, messageId, request.questionId(), actor.userId())).isEqualTo(1L);
        }
        assertThat(jdbc.query("""
            SELECT action_type, actor_id, target_type, target_code, result
            FROM audit_log WHERE target_id = ?
            """, (row, index) -> tuple(row.getString("action_type"), row.getLong("actor_id"),
                row.getString("target_type"), row.getString("target_code"), row.getString("result")), messageId))
            .containsExactlyInAnyOrder(
                tuple("MESSAGE_SENT", actor.userId(), "MESSAGE", result.message().code(), "SUCCESS"),
                tuple("WORKBENCH_REPLY_SENT", actor.userId(), "MESSAGE", result.message().code(), "SUCCESS"));
        assertThat(jdbc.queryForObject("""
            SELECT request_id FROM audit_log WHERE action_type = 'WORKBENCH_REPLY_SENT' AND target_id = ?
            """, String.class, messageId)).isEqualTo(requestId);
    }

    private void assertWriteCounts(int messages, int bindings) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_message WHERE id <> ?",
            Long.class, SOURCE_MESSAGE)).isEqualTo((long) messages);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_message_dedupe", Long.class))
            .isEqualTo((long) messages);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wb_question_reply", Long.class))
            .isEqualTo((long) bindings);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Long.class))
            .isEqualTo(messages * 2L);
    }

    private String questionStatus(long id) {
        return jdbc.queryForObject("SELECT status FROM wb_question_thread WHERE id = ?", String.class, id);
    }

    private static ReplyRequest request(Long questionId, String content) {
        return new ReplyRequest(ROOM, questionId, content, null, List.of());
    }

    private static CurrentUser actor(int index) {
        return new CurrentUser(index + 1L, CurrentUser.Role.OPS, "U" + (index + 1),
            "并发用户" + (index + 1), 1L, CurrentUser.AccountStatus.ACTIVE);
    }
}
