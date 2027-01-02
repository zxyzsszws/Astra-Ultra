package com.astra.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.MessageCommand;
import com.astra.core.audit.entity.AuditLog;
import com.astra.core.chat.entity.ChatMessage;
import com.astra.core.chat.entity.ChatMessageDedupe;
import com.astra.core.chat.entity.ChatMessageMention;
import com.astra.core.chat.mapper.ChatConversationMapper;
import com.astra.core.chat.service.ChatEventBus;
import com.astra.core.chat.service.MessageCommandImpl;
import com.astra.core.support.CoreMysqlTestBase;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * #66 真实 MySQL（默认 REPEATABLE-READ）幂等并发回归：
 * 同会话 4 并发、同键异参/绑定冲突、外层旧快照回放/引用/冲突/回滚、BR-13 边界；
 * 跨会话（同发送人/不同发送人）30/30 独立发送、外层旧快照并发 30/30 与同事务自回放；
 * 覆盖独立发送锁后建立快照、外层短只读新鲜视图和临时消息 code 高熵占位。
 */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
@Import(MessageIdempotencyConcurrencyMysqlTest.LockSyncConfiguration.class)
class MessageIdempotencyConcurrencyMysqlTest extends CoreMysqlTestBase {
  private static final long CONVERSATION = 4L;
  private static final List<Long> MEMBERS = List.of(2L, 8L, 11L);

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired LockSyncGate lockSyncGate;
  @Autowired ChatEventBus eventBus;
  @Autowired MessageCommand messageCommand;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired HikariDataSource dataSource;

  @BeforeEach
  void disarmLockSyncGate() {
    lockSyncGate.disarm();
  }

  @Test
  void fourConcurrentKeyedRequestsReplayAsOneMessage() throws Exception {
    assertDefaultIsolation();
    String token = login("U008");
    String body = "{\"content\":\"并发同参有键\",\"replyToMessageId\":803,"
        + "\"mentionedUserIds\":[11]}";
    EventCapture capture = subscribeMembers();
    try {
      List<MvcResult> results = runConcurrently(token, List.of(
          new SendCall("concurrent-keyed-1", body), new SendCall("concurrent-keyed-1", body),
          new SendCall("concurrent-keyed-1", body), new SendCall("concurrent-keyed-1", body)));
      assertThat(statuses(results)).containsOnly(200);
      List<JsonNode> bodies = bodies(results);
      assertRequestIds(bodies);
      assertThat(bodies).allSatisfy(this::assertSuccessEnvelope);
      assertThat(bodies.stream().filter(node -> !node.at("/data/deduplicated").asBoolean()).count())
          .isEqualTo(1L);
      Set<Long> ids = messageIds(bodies);
      assertThat(ids).hasSize(1);
      assertThat(bodies).allSatisfy(node -> {
        assertThat(node.at("/data/message/replyTo/messageId").asLong()).isEqualTo(803L);
        assertThat(node.at("/data/message/mentions").size()).isEqualTo(1);
        assertThat(node.at("/data/message/mentions/0/id").asLong()).isEqualTo(11L);
      });
      long messageId = ids.iterator().next();
      assertSingleDelivery("并发同参有键", messageId, 1);
      assertOneEventSet(capture, messageId);
    } finally {
      capture.close();
    }
  }

  @Test
  void fourConcurrentKeylessRequestsReplayAsOneMessage() throws Exception {
    assertDefaultIsolation();
    String token = login("U008");
    String body = "{\"content\":\"并发同参无键\",\"replyToMessageId\":803,"
        + "\"mentionedUserIds\":[11]}";
    EventCapture capture = subscribeMembers();
    try {
      List<MvcResult> results = runConcurrently(token, List.of(
          new SendCall(null, body), new SendCall(null, body),
          new SendCall(null, body), new SendCall(null, body)));
      assertThat(statuses(results)).containsOnly(200);
      List<JsonNode> bodies = bodies(results);
      assertRequestIds(bodies);
      assertThat(bodies).allSatisfy(this::assertSuccessEnvelope);
      assertThat(bodies.stream().filter(node -> !node.at("/data/deduplicated").asBoolean()).count())
          .isEqualTo(1L);
      Set<Long> ids = messageIds(bodies);
      assertThat(ids).hasSize(1);
      assertThat(bodies).allSatisfy(node -> {
        assertThat(node.at("/data/message/replyTo/messageId").asLong()).isEqualTo(803L);
        assertThat(node.at("/data/message/mentions/0/id").asLong()).isEqualTo(11L);
      });
      long messageId = ids.iterator().next();
      assertSingleDelivery("并发同参无键", messageId, 1);
      assertOneEventSet(capture, messageId);
    } finally {
      capture.close();
    }
  }

  @Test
  void fourConcurrentRequestsWithSameKeyAndDifferentContentYieldOneSuccessAndConflicts()
      throws Exception {
    assertDefaultIsolation();
    String token = login("U008");
    EventCapture capture = subscribeMembers();
    try {
      List<MvcResult> results = runConcurrently(token, List.of(
          new SendCall("concurrent-conflict-key", "{\"content\":\"同键异参-0\"}"),
          new SendCall("concurrent-conflict-key", "{\"content\":\"同键异参-1\"}"),
          new SendCall("concurrent-conflict-key", "{\"content\":\"同键异参-2\"}"),
          new SendCall("concurrent-conflict-key", "{\"content\":\"同键异参-3\"}")));
      assertThat(statuses(results)).containsExactlyInAnyOrder(200, 409, 409, 409);
      List<JsonNode> bodies = bodies(results);
      assertRequestIds(bodies);
      JsonNode success = bodies.stream().filter(node -> "OK".equals(node.path("code").asText()))
          .findFirst().orElseThrow();
      assertThat(success.at("/data/deduplicated").asBoolean()).isFalse();
      long messageId = success.at("/data/message/id").asLong();
      assertThat(bodies.stream().filter(node -> "CONFLICT".equals(node.path("code").asText())))
          .hasSize(3).allSatisfy(node -> assertThat(node.path("requestId").asText()).isNotBlank());
      assertThat(messages.selectCount(new LambdaQueryWrapper<ChatMessage>()
          .eq(ChatMessage::getConversationId, CONVERSATION))).isEqualTo(3);
      assertThat(dedupes.selectCount(null)).isEqualTo(1);
      assertThat(audits.selectCount(new LambdaQueryWrapper<AuditLog>()
          .eq(AuditLog::getActionType, "MESSAGE_SENT"))).isEqualTo(1);
      assertThat(mentions.selectCount(new LambdaQueryWrapper<ChatMessageMention>()
          .eq(ChatMessageMention::getMessageId, messageId))).isZero();
      assertOneEventSet(capture, messageId);
    } finally {
      capture.close();
    }
  }

  @Test
  void fourConcurrentRequestsWithSameKeyButDifferentMentionsOrReplyYieldOneSuccessAndConflicts()
      throws Exception {
    assertDefaultIsolation();
    String token = login("U008");
    EventCapture capture = subscribeMembers();
    try {
      List<MvcResult> results = runConcurrently(token, List.of(
          new SendCall("concurrent-binding-key", "{\"content\":\"并发绑定冲突\"}"),
          new SendCall("concurrent-binding-key",
              "{\"content\":\"并发绑定冲突\",\"mentionedUserIds\":[11]}"),
          new SendCall("concurrent-binding-key",
              "{\"content\":\"并发绑定冲突\",\"replyToMessageId\":803}"),
          new SendCall("concurrent-binding-key", "{\"content\":\"并发绑定冲突\","
              + "\"replyToMessageId\":803,\"mentionedUserIds\":[11]}")));
      assertThat(statuses(results)).containsExactlyInAnyOrder(200, 409, 409, 409);
      List<JsonNode> bodies = bodies(results);
      assertRequestIds(bodies);
      JsonNode success = bodies.stream().filter(node -> "OK".equals(node.path("code").asText()))
          .findFirst().orElseThrow();
      assertThat(success.at("/data/deduplicated").asBoolean()).isFalse();
      long messageId = success.at("/data/message/id").asLong();
      assertThat(messages.selectCount(new LambdaQueryWrapper<ChatMessage>()
          .eq(ChatMessage::getConversationId, CONVERSATION))).isEqualTo(3);
      assertThat(dedupes.selectCount(null)).isEqualTo(1);
      assertThat(audits.selectCount(new LambdaQueryWrapper<AuditLog>()
          .eq(AuditLog::getActionType, "MESSAGE_SENT"))).isEqualTo(1);
      assertOneEventSet(capture, messageId);
    } finally {
      capture.close();
    }
  }

  @Test
  void outerTransactionWithEarlierSnapshotReplaysCommittedKeyedMessage() throws Exception {
    assertDefaultIsolation();
    String content = "外层快照同键";
    String key = "outer-snapshot-key";
    MessageCommand.Send command =
        new MessageCommand.Send(CONVERSATION, content, 803L, Set.of(11L), key, "chat");
    EventCapture capture = subscribeMembers();
    ExecutorService pool = Executors.newSingleThreadExecutor();
    CountDownLatch snapshotReady = new CountDownLatch(1);
    CountDownLatch winnerDone = new CountDownLatch(1);
    AtomicReference<MessageCommand.Result> winner = new AtomicReference<>();
    AtomicReference<Throwable> winnerFailure = new AtomicReference<>();
    Future<?> winnerFuture = pool.submit(() -> {
      try {
        awaitLatch(snapshotReady, 10);
        winner.set(messageCommand.send(U008, command));
      } catch (Throwable ex) {
        winnerFailure.set(ex);
      } finally {
        winnerDone.countDown();
      }
    });
    TransactionTemplate outer = new TransactionTemplate(transactionManager);
    try {
      MessageCommand.Result replay = outer.execute(status -> {
        // 外层事务先做一次普通读，建立早于先提交者的一致性读快照。
        assertThat(messages.selectById(803L)).isNotNull();
        snapshotReady.countDown();
        awaitLatch(winnerDone, 30);
        return messageCommand.send(U008, command);
      });
      winnerFuture.get(30, TimeUnit.SECONDS);
      assertThat(winnerFailure.get()).isNull();
      assertThat(winner.get()).isNotNull();
      assertThat(replay).isNotNull();
      assertThat(replay.deduplicated()).isTrue();
      assertThat(replay.message().id()).isEqualTo(winner.get().message().id());
      assertThat(replay.message().mentionedUserIds()).containsExactly(11L);
      long messageId = winner.get().message().id();
      assertSingleDelivery(content, messageId, 1);
      assertOneEventSet(capture, messageId);
    } finally {
      capture.close();
      pool.shutdownNow();
    }
  }

  @Test
  void outerTransactionWithEarlierSnapshotCanReferenceCommittedMessage() throws Exception {
    assertDefaultIsolation();
    MessageCommand.Send first =
        new MessageCommand.Send(CONVERSATION, "被引用的新消息", null, Set.of(), null, "chat");
    ExecutorService pool = Executors.newSingleThreadExecutor();
    CountDownLatch snapshotReady = new CountDownLatch(1);
    CountDownLatch winnerDone = new CountDownLatch(1);
    AtomicReference<MessageCommand.Result> winner = new AtomicReference<>();
    AtomicReference<Throwable> winnerFailure = new AtomicReference<>();
    Future<?> winnerFuture = pool.submit(() -> {
      try {
        awaitLatch(snapshotReady, 10);
        winner.set(messageCommand.send(U008, first));
      } catch (Throwable ex) {
        winnerFailure.set(ex);
      } finally {
        winnerDone.countDown();
      }
    });
    TransactionTemplate outer = new TransactionTemplate(transactionManager);
    try {
      MessageCommand.Result reply = outer.execute(status -> {
        assertThat(messages.selectById(803L)).isNotNull();
        snapshotReady.countDown();
        awaitLatch(winnerDone, 30);
        long targetId = winner.get() == null ? -1L : winner.get().message().id();
        return messageCommand.send(U008, new MessageCommand.Send(
            CONVERSATION, "引用外层期间提交的新消息", targetId, Set.of(), null, "chat"));
      });
      winnerFuture.get(30, TimeUnit.SECONDS);
      assertThat(winnerFailure.get()).isNull();
      assertThat(winner.get()).isNotNull();
      assertThat(reply).isNotNull();
      assertThat(reply.deduplicated()).isFalse();
      assertThat(reply.message().replyToMessageId()).isEqualTo(winner.get().message().id());
      long winnerId = winner.get().message().id();
      long replyId = reply.message().id();
      assertThat(replyId).isNotEqualTo(winnerId);
      assertThat(messages.selectCount(new LambdaQueryWrapper<ChatMessage>()
          .eq(ChatMessage::getConversationId, CONVERSATION))).isEqualTo(4);
      assertThat(dedupes.selectCount(null)).isEqualTo(2);
      assertThat(audits.selectCount(new LambdaQueryWrapper<AuditLog>()
          .eq(AuditLog::getActionType, "MESSAGE_SENT"))).isEqualTo(2);
      assertThat(messages.selectById(replyId).getReplyToMessageId()).isEqualTo(winnerId);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void outerTransactionWithEarlierSnapshotRejectsChangedContent() throws Exception {
    assertDefaultIsolation();
    String key = "outer-conflict-key";
    MessageCommand.Send winnerCommand =
        new MessageCommand.Send(CONVERSATION, "外层原参", null, Set.of(), key, "chat");
    ExecutorService pool = Executors.newSingleThreadExecutor();
    CountDownLatch snapshotReady = new CountDownLatch(1);
    CountDownLatch winnerDone = new CountDownLatch(1);
    AtomicReference<MessageCommand.Result> winner = new AtomicReference<>();
    AtomicReference<Throwable> winnerFailure = new AtomicReference<>();
    Future<?> winnerFuture = pool.submit(() -> {
      try {
        awaitLatch(snapshotReady, 10);
        winner.set(messageCommand.send(U008, winnerCommand));
      } catch (Throwable ex) {
        winnerFailure.set(ex);
      } finally {
        winnerDone.countDown();
      }
    });
    TransactionTemplate outer = new TransactionTemplate(transactionManager);
    try {
      assertThatThrownBy(() -> outer.executeWithoutResult(status -> {
        assertThat(messages.selectById(803L)).isNotNull();
        snapshotReady.countDown();
        awaitLatch(winnerDone, 30);
        messageCommand.send(U008,
            new MessageCommand.Send(CONVERSATION, "外层改参", null, Set.of(), key, "chat"));
      })).isInstanceOfSatisfying(BusinessException.class,
          ex -> assertThat(ex.code()).isEqualTo(ErrorCode.CONFLICT));
      winnerFuture.get(30, TimeUnit.SECONDS);
      assertThat(winnerFailure.get()).isNull();
      assertThat(winner.get()).isNotNull();
      long messageId = winner.get().message().id();
      assertSingleDelivery("外层原参", messageId, 0);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void outerRollbackLeavesNoMessageDedupeAuditOrNotification() {
    assertDefaultIsolation();
    long beforeMessages = messages.selectCount(null);
    long beforeMentions = mentions.selectCount(null);
    long beforeDedupes = dedupes.selectCount(null);
    long beforeAudits = audits.selectCount(null);
    EventCapture capture = subscribeMembers();
    TransactionTemplate outer = new TransactionTemplate(transactionManager);
    try {
      assertThatThrownBy(() -> outer.executeWithoutResult(status -> {
        messageCommand.send(U008, new MessageCommand.Send(
            CONVERSATION, "外层失败回滚", 803L, Set.of(11L), "outer-rollback-key", "chat"));
        throw new IllegalStateException("模拟外层提交失败");
      })).isInstanceOfSatisfying(IllegalStateException.class,
          ex -> assertThat(ex.getMessage()).isEqualTo("模拟外层提交失败"));
      assertThat(messages.selectCount(null)).isEqualTo(beforeMessages);
      assertThat(mentions.selectCount(null)).isEqualTo(beforeMentions);
      assertThat(dedupes.selectCount(null)).isEqualTo(beforeDedupes);
      assertThat(audits.selectCount(null)).isEqualTo(beforeAudits);
      assertThat(capture.events().values()).allSatisfy(events -> assertThat(events).isEmpty());
    } finally {
      capture.close();
    }
  }

  @Test
  void br13ClientKeyAndContentWindowBoundariesAreEnforcedOnMysql() {
    assertDefaultIsolation();
    MessageCommand.Send keyed =
        new MessageCommand.Send(CONVERSATION, "保留期旧", null, Set.of(), "retention-key", "chat");
    MessageCommand.Result first = messageCommand.send(U008, keyed);
    ChatMessageDedupe row = dedupeRow(first.message().id());

    row.setCreatedAt(LocalDateTime.now(ZONE).minusHours(23).minusMinutes(59));
    dedupes.updateById(row);
    assertThatThrownBy(() -> messageCommand.send(U008,
        new MessageCommand.Send(CONVERSATION, "保留期新", null, Set.of(), "retention-key", "chat")))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.CONFLICT));

    row.setCreatedAt(LocalDateTime.now(ZONE).minusHours(24).minusMinutes(1));
    dedupes.updateById(row);
    MessageCommand.Result afterExpiry = messageCommand.send(U008,
        new MessageCommand.Send(CONVERSATION, "保留期新", null, Set.of(), "retention-key", "chat"));
    assertThat(afterExpiry.deduplicated()).isFalse();
    assertThat(afterExpiry.message().id()).isNotEqualTo(first.message().id());
    MessageCommand.Result keyReplay = messageCommand.send(U008,
        new MessageCommand.Send(CONVERSATION, "保留期新", null, Set.of(), "retention-key", "chat"));
    assertThat(keyReplay.deduplicated()).isTrue();
    assertThat(keyReplay.message().id()).isEqualTo(afterExpiry.message().id());

    MessageCommand.Send noKey =
        new MessageCommand.Send(CONVERSATION, "窗口重复", null, Set.of(), null, "chat");
    MessageCommand.Result windowFirst = messageCommand.send(U008, noKey);
    MessageCommand.Result windowReplay = messageCommand.send(U008, noKey);
    assertThat(windowReplay.deduplicated()).isTrue();
    assertThat(windowReplay.message().id()).isEqualTo(windowFirst.message().id());
    ChatMessageDedupe windowRow = dedupeRow(windowFirst.message().id());
    windowRow.setDedupeBucket(windowRow.getDedupeBucket() - 1);
    windowRow.setCreatedAt(LocalDateTime.now(ZONE).minusSeconds(61));
    dedupes.updateById(windowRow);
    MessageCommand.Result windowAfter = messageCommand.send(U008, noKey);
    assertThat(windowAfter.deduplicated()).isFalse();
    assertThat(windowAfter.message().id()).isNotEqualTo(windowFirst.message().id());
  }

  @Test
  void outerTransactionReplaysOwnUncommittedKeyedAndKeylessSend() {
    assertDefaultIsolation();
    long messagesBefore = messages.selectCount(null);
    long dedupesBefore = dedupes.selectCount(null);
    long auditsBefore = messageAuditCount();
    TransactionTemplate outer = new TransactionTemplate(transactionManager);
    outer.executeWithoutResult(status -> {
      MessageCommand.Send keyed = new MessageCommand.Send(
          CONVERSATION, "外层未提交同键", null, Set.of(), "outer-own-key", "chat");
      MessageCommand.Result firstKeyed = messageCommand.send(U008, keyed);
      MessageCommand.Result replayKeyed = messageCommand.send(U008, keyed);
      assertThat(replayKeyed.deduplicated()).isTrue();
      assertThat(replayKeyed.message().id()).isEqualTo(firstKeyed.message().id());

      MessageCommand.Send keyless = new MessageCommand.Send(
          CONVERSATION, "外层未提交无键", null, Set.of(), null, "chat");
      MessageCommand.Result firstKeyless = messageCommand.send(U008, keyless);
      MessageCommand.Result replayKeyless = messageCommand.send(U008, keyless);
      assertThat(replayKeyless.deduplicated()).isTrue();
      assertThat(replayKeyless.message().id()).isEqualTo(firstKeyless.message().id());
    });
    assertThat(messages.selectCount(null)).isEqualTo(messagesBefore + 2);
    assertThat(dedupes.selectCount(null)).isEqualTo(dedupesBefore + 2);
    assertThat(messageAuditCount()).isEqualTo(auditsBefore + 2);
  }

  @Test
  void fourOuterTransactionsWithEarlierSnapshotReplaySameKey() throws Exception {
    assertDefaultIsolation();
    String content = "外层四并发同键";
    String key = "outer-four-concurrent-key";
    MessageCommand.Send command =
        new MessageCommand.Send(CONVERSATION, content, null, Set.of(), key, "chat");
    long messagesBefore = messages.selectCount(null);
    long dedupesBefore = dedupes.selectCount(null);
    long auditsBefore = messageAuditCount();
    EventCapture capture = subscribeMembers();
    ExecutorService pool = Executors.newFixedThreadPool(4);
    TransactionTemplate outer = new TransactionTemplate(transactionManager);
    CountDownLatch readsDone = new CountDownLatch(4);
    CountDownLatch go = new CountDownLatch(1);
    List<Future<MessageCommand.Result>> futures = new ArrayList<>();
    try {
      for (int i = 0; i < 4; i++) {
        futures.add(pool.submit(() -> outer.execute(status -> {
          assertThat(users.selectById(8L)).isNotNull();
          readsDone.countDown();
          awaitLatch(go, 30);
          return messageCommand.send(U008, command);
        })));
      }
      assertThat(readsDone.await(30, TimeUnit.SECONDS)).isTrue();
      go.countDown();
      List<MessageCommand.Result> results = new ArrayList<>();
      for (Future<MessageCommand.Result> future : futures) {
        results.add(future.get(60, TimeUnit.SECONDS));
      }
      assertThat(results).allSatisfy(result -> assertThat(result).isNotNull());
      assertThat(results.stream().filter(result -> !result.deduplicated()).count()).isEqualTo(1);
      assertThat(results.stream().map(result -> result.message().id()).distinct().count())
          .isEqualTo(1);
      long messageId = results.get(0).message().id();
      assertThat(messages.selectCount(null)).isEqualTo(messagesBefore + 1);
      assertThat(dedupes.selectCount(null)).isEqualTo(dedupesBefore + 1);
      assertThat(messageAuditCount()).isEqualTo(auditsBefore + 1);
      assertOneEventSet(capture, messageId);
    } finally {
      go.countDown();
      capture.close();
      pool.shutdownNow();
    }
  }

  @Test
  void tenOuterTransactionsSendFromDifferentMembersWithDefaultPool() throws Exception {
    assertDefaultIsolation();
    int senderCount = 10;
    assertThat(dataSource.getMaximumPoolSize()).isEqualTo(senderCount);
    List<Long> senderIds = new ArrayList<>();
    for (long id = 30; id < 30 + senderCount; id++) {
      user(id, "pool-" + id, "并发用户 " + id, 2, "测试", "OPS", "ACTIVE", null, false);
      member(CONVERSATION, id);
      senderIds.add(id);
    }
    List<Long> recipients = new ArrayList<>(MEMBERS);
    recipients.addAll(senderIds);
    long messagesBefore = messages.selectCount(null);
    long dedupesBefore = dedupes.selectCount(null);
    long auditsBefore = messageAuditCount();
    TransactionTemplate outer = new TransactionTemplate(transactionManager);
    ExecutorService pool = Executors.newFixedThreadPool(senderCount);
    try (EventCapture capture = subscribeMembers(recipients)) {
      List<Long> messageIds = new ArrayList<>();
      for (int round = 0; round < 3; round++) {
        CountDownLatch snapshots = new CountDownLatch(senderCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MessageCommand.Result>> sends = new ArrayList<>();
        for (long senderId : senderIds) {
          String content = "默认连接池并发 " + round + "-" + senderId;
          sends.add(pool.submit(() -> outer.execute(status -> {
            var user = users.selectById(senderId);
            CurrentUser sender = new CurrentUser(senderId, CurrentUser.Role.OPS, user.getAccount(),
                user.getName(), user.getDepartmentId(), CurrentUser.AccountStatus.ACTIVE);
            snapshots.countDown();
            awaitLatch(start, 15);
            return messageCommand.send(sender, new MessageCommand.Send(
                CONVERSATION, content, 803L, Set.of(11L), content, "workbench:20"));
          })));
        }
        try {
          assertThat(snapshots.await(15, TimeUnit.SECONDS)).isTrue();
          assertThat(dataSource.getHikariPoolMXBean().getActiveConnections()).isEqualTo(senderCount);
        } finally {
          start.countDown();
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        for (Future<MessageCommand.Result> send : sends) {
          MessageCommand.Result result = send.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
          assertThat(result.deduplicated()).isFalse();
          assertThat(result.message().replyToMessageId()).isEqualTo(803L);
          assertThat(result.message().mentionedUserIds()).containsExactly(11L);
          messageIds.add(result.message().id());
        }
      }
      assertThat(messageIds).hasSize(30).doesNotHaveDuplicates();
      assertThat(messages.selectCount(null)).isEqualTo(messagesBefore + 30);
      assertThat(dedupes.selectCount(null)).isEqualTo(dedupesBefore + 30);
      assertThat(messageAuditCount()).isEqualTo(auditsBefore + 30);
      assertEventsFor(messageIds, capture);
    } finally {
      pool.shutdownNow();
      assertThat(pool.awaitTermination(35, TimeUnit.SECONDS)).isTrue();
    }
  }

  @Test
  void explicitNonPositiveReplyIdsCannotCreateOrReplayMessages() throws Exception {
    String token = login("U008");
    long messagesBefore = messages.selectCount(null);
    long dedupesBefore = dedupes.selectCount(null);
    long auditsBefore = messageAuditCount();
    try (EventCapture capture = subscribeMembers()) {
      List<MvcResult> first = runConcurrently(token, List.of(
          new SendCall("invalid-new", "{\"content\":\"无效引用\",\"replyToMessageId\":0}")));
      assertThat(statuses(first)).containsExactly(400);
      assertRequestIds(bodies(first));
      assertThat(messages.selectCount(null)).isEqualTo(messagesBefore);
      assertThat(dedupes.selectCount(null)).isEqualTo(dedupesBefore);
      assertThat(messageAuditCount()).isEqualTo(auditsBefore);
      assertThat(capture.events().values()).allSatisfy(events -> assertThat(events).isEmpty());

      List<MvcResult> accepted = runConcurrently(token, List.of(
          new SendCall("valid-key", "{\"content\":\"合法缺省\"}")));
      assertThat(statuses(accepted)).containsExactly(200);
      long messageId = messageIds(bodies(accepted)).iterator().next();
      for (long invalid : List.of(0L, -1L)) {
        List<MvcResult> retries = runConcurrently(token, List.of(new SendCall("valid-key",
            "{\"content\":\"合法缺省\",\"replyToMessageId\":" + invalid + "}")));
        assertThat(statuses(retries)).containsExactly(400);
        assertRequestIds(bodies(retries));
      }
      var nullReply = runConcurrently(token, List.of(new SendCall("valid-key",
          "{\"content\":\"合法缺省\",\"replyToMessageId\":null}")));
      assertThat(statuses(nullReply)).containsExactly(200);
      assertThat(messageIds(bodies(nullReply))).containsExactly(messageId);
      assertThat(bodies(nullReply).get(0).at("/data/deduplicated").asBoolean()).isTrue();
      assertThat(messages.selectCount(null)).isEqualTo(messagesBefore + 1);
      assertThat(dedupes.selectCount(null)).isEqualTo(dedupesBefore + 1);
      assertThat(messageAuditCount()).isEqualTo(auditsBefore + 1);
      assertOneEventSet(capture, messageId);
    }
  }

  @Test
  void crossConversationSameSenderKeyedAndKeylessSendsAllSucceed() throws Exception {
    assertDefaultIsolation();
    addCrossConversationFixtures();
    String token = login("U008");
    long messagesBefore = messages.selectCount(null);
    long dedupesBefore = dedupes.selectCount(null);
    long auditsBefore = messageAuditCount();
    EventCapture capture = subscribeMembers();
    List<Long> ids = new ArrayList<>();
    try {
      for (int round = 0; round < 10; round++) {
        List<HttpSendCall> calls = new ArrayList<>();
        for (long conversationId : List.of(1L, 3L, 4L)) {
          String content = "case-" + round + "-room-" + conversationId;
          String key = round % 2 == 0 ? content : null;
          calls.add(new HttpSendCall(token, conversationId, key,
              "{\"content\":\"" + content + "\"}"));
        }
        List<MvcResult> results = runConcurrentHttp(calls);
        assertThat(statuses(results)).as("第 %d 轮跨会话独立发送", round).containsOnly(200);
        List<JsonNode> bodies = bodies(results);
        assertRequestIds(bodies);
        assertThat(bodies).allSatisfy(this::assertSuccessEnvelope);
        assertThat(bodies).allSatisfy(node ->
            assertThat(node.at("/data/deduplicated").asBoolean()).isFalse());
        ids.addAll(messageIds(bodies));
      }
      assertThat(ids).hasSize(30).doesNotHaveDuplicates();
      assertThat(messages.selectCount(null)).isEqualTo(messagesBefore + 30);
      assertThat(dedupes.selectCount(null)).isEqualTo(dedupesBefore + 30);
      assertThat(messageAuditCount()).isEqualTo(auditsBefore + 30);
      assertEventsFor(ids, capture);
    } finally {
      capture.close();
    }
  }

  @Test
  void crossConversationDifferentSendersKeyedAndKeylessSendsAllSucceed() throws Exception {
    assertDefaultIsolation();
    addCrossConversationFixtures();
    List<String> tokens = List.of(login("U002"), login("U008"), login("U011"));
    List<Long> senderIds = List.of(2L, 8L, 11L);
    List<Long> conversationIds = List.of(1L, 3L, 4L);
    long messagesBefore = messages.selectCount(null);
    long dedupesBefore = dedupes.selectCount(null);
    long auditsBefore = messageAuditCount();
    EventCapture capture = subscribeMembers();
    List<Long> ids = new ArrayList<>();
    try {
      for (int round = 0; round < 10; round++) {
        List<HttpSendCall> calls = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
          long conversationId = conversationIds.get((i + round) % 3);
          String content = "case-" + round + "-user-" + senderIds.get(i) + "-room-"
              + conversationId;
          String key = round % 2 == 0 ? content : null;
          calls.add(new HttpSendCall(tokens.get(i), conversationId, key,
              "{\"content\":\"" + content + "\"}"));
        }
        List<MvcResult> results = runConcurrentHttp(calls);
        assertThat(statuses(results)).as("第 %d 轮不同发送人跨会话发送", round).containsOnly(200);
        List<JsonNode> bodies = bodies(results);
        assertRequestIds(bodies);
        assertThat(bodies).allSatisfy(this::assertSuccessEnvelope);
        assertThat(bodies).allSatisfy(node ->
            assertThat(node.at("/data/deduplicated").asBoolean()).isFalse());
        ids.addAll(messageIds(bodies));
      }
      assertThat(ids).hasSize(30).doesNotHaveDuplicates();
      assertThat(messages.selectCount(null)).isEqualTo(messagesBefore + 30);
      assertThat(dedupes.selectCount(null)).isEqualTo(dedupesBefore + 30);
      assertThat(messageAuditCount()).isEqualTo(auditsBefore + 30);
      assertEventsFor(ids, capture);
    } finally {
      capture.close();
    }
  }

  @Test
  void crossConversationSendsInsideOuterTransactionWithEarlierSnapshotAllSucceed() throws Exception {
    assertDefaultIsolation();
    addCrossConversationFixtures();
    long messagesBefore = messages.selectCount(null);
    long dedupesBefore = dedupes.selectCount(null);
    long auditsBefore = messageAuditCount();
    EventCapture capture = subscribeMembers();
    ExecutorService pool = Executors.newFixedThreadPool(3);
    TransactionTemplate outer = new TransactionTemplate(transactionManager);
    List<Long> ids = new ArrayList<>();
    try {
      for (int round = 0; round < 10; round++) {
        CountDownLatch readsDone = new CountDownLatch(3);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<MessageCommand.Result>> futures = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
          final long conversationId = List.of(1L, 3L, 4L).get(i);
          final String content = "case-" + round + "-outer-room-" + conversationId;
          final String key = round % 2 == 0 ? content : null;
          futures.add(pool.submit(() -> outer.execute(status -> {
            // 外层调用方先做一致性读，随后才进入 send；锁会话后必须看到先提交者数据。
            assertThat(users.selectById(8L)).isNotNull();
            readsDone.countDown();
            awaitLatch(go, 30);
            return messageCommand.send(U008, new MessageCommand.Send(
                conversationId, content, null, Set.of(), key, "chat"));
          })));
        }
        try {
          assertThat(readsDone.await(30, TimeUnit.SECONDS))
              .as("第 %d 轮三个外层事务均已建立一致性读快照", round).isTrue();
          go.countDown();
          for (Future<MessageCommand.Result> future : futures) {
            MessageCommand.Result result = future.get(60, TimeUnit.SECONDS);
            assertThat(result).isNotNull();
            assertThat(result.deduplicated()).isFalse();
            ids.add(result.message().id());
          }
        } finally {
          go.countDown();
        }
      }
      assertThat(ids).hasSize(30).doesNotHaveDuplicates();
      assertThat(messages.selectCount(null)).isEqualTo(messagesBefore + 30);
      assertThat(dedupes.selectCount(null)).isEqualTo(dedupesBefore + 30);
      assertThat(messageAuditCount()).isEqualTo(auditsBefore + 30);
      assertEventsFor(ids, capture);
    } finally {
      capture.close();
      pool.shutdownNow();
    }
  }

  private List<MvcResult> runConcurrently(String token, List<SendCall> calls) throws Exception {
    List<HttpSendCall> httpCalls = calls.stream().map(call ->
        new HttpSendCall(token, CONVERSATION, call.idempotencyKey(), call.body())).toList();
    return runConcurrentHttp(httpCalls);
  }

  private List<MvcResult> runConcurrentHttp(List<HttpSendCall> calls) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(calls.size());
    CountDownLatch start = new CountDownLatch(1);
    lockSyncGate.arm(calls.size());
    List<Future<MvcResult>> futures = new ArrayList<>();
    try {
      for (HttpSendCall call : calls) {
        futures.add(pool.submit(() -> {
          start.await();
          MockHttpServletRequestBuilder request =
              post("/api/conversations/" + call.conversationId() + "/messages")
                  .header("Authorization", "Bearer " + call.token())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(call.body());
          if (call.idempotencyKey() != null) {
            request.header("X-Idempotency-Key", call.idempotencyKey());
          }
          return mvc.perform(request).andReturn();
        }));
      }
      start.countDown();
      assertThat(lockSyncGate.awaitArrivals(20, TimeUnit.SECONDS))
          .as("并发请求均已到达会话锁（独立请求在锁后建立快照）").isTrue();
      lockSyncGate.release();
      lockSyncGate.disarm();
      List<MvcResult> results = new ArrayList<>();
      for (Future<MvcResult> future : futures) {
        results.add(future.get(60, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      lockSyncGate.release();
      lockSyncGate.disarm();
      pool.shutdownNow();
    }
  }

  private void addCrossConversationFixtures() {
    for (long conversationId : List.of(1L, 3L)) {
      conversation(conversationId, "C00" + conversationId, "GROUP",
          "跨会话并发回归" + conversationId, null);
      member(conversationId, 2L);
      member(conversationId, 8L);
      member(conversationId, 11L);
    }
  }

  private long messageAuditCount() {
    return audits.selectCount(new LambdaQueryWrapper<AuditLog>()
        .eq(AuditLog::getActionType, "MESSAGE_SENT"));
  }

  private void assertEventsFor(List<Long> messageIds, EventCapture capture) {
    for (long userId : capture.events().keySet()) {
      List<ChatEventBus.ChatSseEvent> events = capture.events().get(userId);
      List<Long> createdIds = events.stream()
          .filter(event -> "message.created".equals(event.eventName()))
          .map(event -> (MessageCommandImpl.MessageCreatedPayload) event.payload())
          .map(MessageCommandImpl.MessageCreatedPayload::messageId)
          .toList();
      assertThat(createdIds).as("用户 %d 的 message.created 次数", userId)
          .containsExactlyInAnyOrderElementsOf(messageIds);
      assertThat(events.stream()
          .filter(event -> "conversation.updated".equals(event.eventName())).count())
          .as("用户 %d 的 conversation.updated 次数", userId)
          .isEqualTo(messageIds.size());
    }
  }

  private void assertDefaultIsolation() {
    assertThat(jdbc.queryForObject("SELECT @@transaction_isolation", String.class))
        .isEqualTo("REPEATABLE-READ");
  }

  private EventCapture subscribeMembers() {
    return subscribeMembers(MEMBERS);
  }

  private EventCapture subscribeMembers(List<Long> recipients) {
    Map<Long, List<ChatEventBus.ChatSseEvent>> events = new ConcurrentHashMap<>();
    List<ChatEventBus.Subscription> subscriptions = new ArrayList<>();
    for (long userId : recipients) {
      List<ChatEventBus.ChatSseEvent> list = new CopyOnWriteArrayList<>();
      events.put(userId, list);
      subscriptions.add(eventBus.subscribe(userId, list::add));
    }
    return new EventCapture(events, subscriptions);
  }

  private void assertOneEventSet(EventCapture capture, long messageId) {
    for (long userId : MEMBERS) {
      List<ChatEventBus.ChatSseEvent> events = capture.events().get(userId);
      assertThat(events).as("用户 %d 的提交后通知", userId)
          .extracting(ChatEventBus.ChatSseEvent::eventName)
          .containsExactlyInAnyOrder("message.created", "conversation.updated");
      ChatEventBus.ChatSseEvent created = events.stream()
          .filter(event -> "message.created".equals(event.eventName())).findFirst().orElseThrow();
      assertThat(created.payload()).isInstanceOf(MessageCommandImpl.MessageCreatedPayload.class);
      assertThat(((MessageCommandImpl.MessageCreatedPayload) created.payload()).messageId())
          .isEqualTo(messageId);
    }
  }

  private void assertSingleDelivery(String content, long messageId, int mentionCount) {
    assertThat(messages.selectCount(new LambdaQueryWrapper<ChatMessage>()
        .eq(ChatMessage::getContent, content))).isEqualTo(1);
    assertThat(dedupes.selectCount(null)).isEqualTo(1);
    assertThat(audits.selectCount(new LambdaQueryWrapper<AuditLog>()
        .eq(AuditLog::getActionType, "MESSAGE_SENT"))).isEqualTo(1);
    assertThat(mentions.selectCount(new LambdaQueryWrapper<ChatMessageMention>()
        .eq(ChatMessageMention::getMessageId, messageId))).isEqualTo(mentionCount);
  }

  private void assertRequestIds(List<JsonNode> bodies) {
    assertThat(bodies).allSatisfy(body ->
        assertThat(body.path("requestId").asText()).isNotBlank());
    assertThat(bodies.stream().map(body -> body.path("requestId").asText()).distinct().count())
        .isEqualTo(bodies.size());
  }

  private void assertSuccessEnvelope(JsonNode body) {
    assertThat(body.path("code").asText()).isEqualTo("OK");
    assertThat(body.at("/data/message/id").asLong()).isPositive();
  }

  private ChatMessageDedupe dedupeRow(long messageId) {
    return dedupes.selectList(new LambdaQueryWrapper<ChatMessageDedupe>()
        .eq(ChatMessageDedupe::getMessageId, messageId)).get(0);
  }

  private List<Integer> statuses(List<MvcResult> results) {
    return results.stream().map(result -> result.getResponse().getStatus()).toList();
  }

  private List<JsonNode> bodies(List<MvcResult> results) throws Exception {
    List<JsonNode> bodies = new ArrayList<>();
    for (MvcResult result : results) {
      bodies.add(json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)));
    }
    return bodies;
  }

  private Set<Long> messageIds(List<JsonNode> bodies) {
    return bodies.stream().map(body -> body.at("/data/message/id").asLong())
        .collect(Collectors.toSet());
  }

  private String login(String account) throws Exception {
    MvcResult result = mvc.perform(post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"" + account + "\",\"password\":\"" + PASSWORD + "\"}"))
        .andReturn();
    assertThat(result.getResponse().getStatus()).isEqualTo(200);
    return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .at("/data/token").asText();
  }

  private static void awaitLatch(CountDownLatch latch, long seconds) {
    try {
      assertThat(latch.await(seconds, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(ex);
    }
  }

  record SendCall(String idempotencyKey, String body) {}

  record HttpSendCall(String token, long conversationId, String idempotencyKey, String body) {}

  private record EventCapture(Map<Long, List<ChatEventBus.ChatSseEvent>> events,
                              List<ChatEventBus.Subscription> subscriptions) implements AutoCloseable {
    @Override
    public void close() {
      subscriptions.forEach(ChatEventBus.Subscription::close);
    }
  }

  /** 让所有请求到达 lockById 同步屏障；独立请求在会话锁后建立快照，外层请求可能已有旧快照。 */
  static final class LockSyncGate {
    private volatile CountDownLatch arrivals;
    private volatile CountDownLatch release;

    void arm(int count) {
      arrivals = new CountDownLatch(count);
      release = new CountDownLatch(1);
    }

    boolean awaitArrivals(long timeout, TimeUnit unit) throws InterruptedException {
      CountDownLatch current = arrivals;
      return current != null && current.await(timeout, unit);
    }

    void arriveAndWait() {
      CountDownLatch currentArrivals = arrivals;
      CountDownLatch currentRelease = release;
      if (currentArrivals == null || currentRelease == null) {
        return;
      }
      currentArrivals.countDown();
      try {
        if (!currentRelease.await(15, TimeUnit.SECONDS)) {
          throw new IllegalStateException("并发同步屏障等待超时");
        }
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(ex);
      }
    }

    void release() {
      CountDownLatch current = release;
      if (current != null) {
        current.countDown();
      }
    }

    void disarm() {
      arrivals = null;
      release = null;
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class LockSyncConfiguration {
    @Bean
    LockSyncGate lockSyncGate() {
      return new LockSyncGate();
    }

    @Bean
    @Primary
    ChatConversationMapper syncChatConversationMapper(ApplicationContext context, LockSyncGate gate) {
      ChatConversationMapper real = null;
      for (String name : context.getBeanNamesForType(ChatConversationMapper.class)) {
        if (!"syncChatConversationMapper".equals(name)) {
          real = context.getBean(name, ChatConversationMapper.class);
          break;
        }
      }
      if (real == null) {
        throw new IllegalStateException("找不到真实 ChatConversationMapper Bean");
      }
      ChatConversationMapper delegate = real;
      return (ChatConversationMapper) Proxy.newProxyInstance(
          ChatConversationMapper.class.getClassLoader(),
          new Class<?>[] {ChatConversationMapper.class}, (proxy, method, args) -> {
            if ("lockById".equals(method.getName())) {
              gate.arriveAndWait();
            }
            try {
              return method.invoke(delegate, args == null ? new Object[0] : args);
            } catch (InvocationTargetException ex) {
              throw ex.getCause();
            }
          });
    }
  }
}
