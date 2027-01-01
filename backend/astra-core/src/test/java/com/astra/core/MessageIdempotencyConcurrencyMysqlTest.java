package com.astra.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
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
 * 4 个独立 HTTP 发送在会话锁前均已建立事务快照，锁后必须通过当前读看到先提交者的去重记录、
 * 原消息与提及；覆盖同参（有键/无键）、同键异参、外层一致读事务与回滚、BR-13 时间边界。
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

  private List<MvcResult> runConcurrently(String token, List<SendCall> calls) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(calls.size());
    CountDownLatch start = new CountDownLatch(1);
    lockSyncGate.arm(calls.size());
    List<Future<MvcResult>> futures = new ArrayList<>();
    try {
      for (SendCall call : calls) {
        futures.add(pool.submit(() -> {
          start.await();
          MockHttpServletRequestBuilder request = post("/api/conversations/4/messages")
              .header("Authorization", "Bearer " + token)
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
          .as("并发请求均已在事务内建立快照并到达会话锁").isTrue();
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

  private void assertDefaultIsolation() {
    assertThat(jdbc.queryForObject("SELECT @@transaction_isolation", String.class))
        .isEqualTo("REPEATABLE-READ");
  }

  private EventCapture subscribeMembers() {
    Map<Long, List<ChatEventBus.ChatSseEvent>> events = new ConcurrentHashMap<>();
    List<ChatEventBus.Subscription> subscriptions = new ArrayList<>();
    for (long userId : MEMBERS) {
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

  private record EventCapture(Map<Long, List<ChatEventBus.ChatSseEvent>> events,
                              List<ChatEventBus.Subscription> subscriptions) implements AutoCloseable {
    @Override
    public void close() {
      subscriptions.forEach(ChatEventBus.Subscription::close);
    }
  }

  /** 让所有请求在自己的 REPEATABLE-READ 事务内先建立快照，再一起进入 lockById。 */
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
