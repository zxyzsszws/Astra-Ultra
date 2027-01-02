package com.astra.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.core.api.MessageCommand;
import com.astra.core.api.MessageQuery;
import com.astra.core.support.CoreMysqlTestBase;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * #54 稳定快照分页：1,500 条稀疏 ID、跨页同毫秒、完整正文、边界页长、游标安全、撤权、
 * 快照后新增、迟提交并发与索引 EXPLAIN。
 */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
class MessagePageMysqlTest extends CoreMysqlTestBase {
  private static final long CONVERSATION = 5L;
  private static final OffsetDateTime FROM =
      OffsetDateTime.of(2026, 11, 1, 0, 0, 0, 0, ZoneOffset.ofHours(8));
  private static final OffsetDateTime TO =
      OffsetDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZoneOffset.ofHours(8));
  private static final LocalDateTime BASE_SENT_AT = LocalDateTime.of(2026, 11, 1, 10, 0);

  @Autowired MessageQuery messageQuery;
  @Autowired MessageCommand messageCommand;
  @Autowired JdbcTemplate jdbc;
  @Autowired DataSource dataSource;

  @BeforeEach
  void seedStablePageFixture() {
    conversation(5, "C005", "GROUP", "智能化项目推进群", null);
    member(5, 2);
    member(5, 8);
    member(5, 11);

    List<Object[]> batch = new ArrayList<>();
    for (int i = 0; i < 1500; i++) {
      long id = messageId(i);
      LocalDateTime sentAt = sentAt(i);
      // 每 3 条共享同一毫秒时间戳，且 3 不整除页长，确保同时间消息跨页。
      batch.add(new Object[] {id, "MA" + id, CONVERSATION, 2L, contentFor(i), sentAt, null});
    }
    jdbc.batchUpdate("INSERT INTO chat_message (id, code, conversation_id, sender_id, content, "
        + "sent_at, reply_to_message_id) VALUES (?,?,?,?,?,?,?)", batch);
  }

  @Test
  void pagesThroughFifteenHundredMessagesWithFullContentInStableOrder() {
    List<Long> order = new ArrayList<>();
    List<String> contents = new ArrayList<>();
    String cursor = null;
    int pages = 0;
    MessageQuery.Page last;
    do {
      last = messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, cursor, 100);
      assertThat(last.items()).hasSize(100);
      pages++;
      for (MessageQuery.Message item : last.items()) {
        order.add(item.id());
        contents.add(item.content());
        assertThat(item.conversationId()).isEqualTo(CONVERSATION);
      }
      if (last.hasMore()) {
        assertThat(last.nextCursor()).isNotBlank();
      } else {
        assertThat(last.nextCursor()).isNull();
      }
      cursor = last.nextCursor();
    } while (cursor != null && pages < 20);

    List<Long> expectedIds = new ArrayList<>();
    List<String> expectedContents = new ArrayList<>();
    for (int i = 1499; i >= 0; i--) {
      expectedIds.add(messageId(i));
      expectedContents.add(contentFor(i));
    }
    assertThat(pages).isEqualTo(15);
    assertThat(order).containsExactlyElementsOf(expectedIds);
    assertThat(order).doesNotHaveDuplicates();
    assertThat(contents).containsExactlyElementsOf(expectedContents);
    assertThat(contents).anyMatch(content -> content.length() > 600);
    assertThat(last.hasMore()).isFalse();
    assertThat(last.nextCursor()).isNull();
  }

  @Test
  void supportsPageSizesOneAndNinetyNineAndValidatesLimits() {
    MessageQuery.Page single = messageQuery.visiblePage(U002, 4, FROM, TO, null, 1);
    assertThat(single.items()).extracting(MessageQuery.Message::id).containsExactly(803L);
    assertThat(single.hasMore()).isTrue();
    MessageQuery.Page second =
        messageQuery.visiblePage(U002, 4, FROM, TO, single.nextCursor(), 1);
    assertThat(second.items()).extracting(MessageQuery.Message::id).containsExactly(660L);
    assertThat(second.hasMore()).isFalse();
    assertThat(second.nextCursor()).isNull();

    List<Long> ids = new ArrayList<>();
    String cursor = null;
    int pages = 0;
    do {
      MessageQuery.Page page =
          messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, cursor, 99);
      assertThat(page.items().size()).isBetween(1, 99);
      ids.addAll(page.items().stream().map(MessageQuery.Message::id).toList());
      pages++;
      cursor = page.nextCursor();
    } while (cursor != null && pages < 30);
    assertThat(pages).isEqualTo(16);
    assertThat(ids).hasSize(1500).doesNotHaveDuplicates();

    assertThat(business(() -> messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, null, 0)).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(business(() -> messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, null, 101)).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(business(() -> messageQuery.visiblePage(U002, CONVERSATION, TO, FROM, null, 10)).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
  }

  @Test
  void emptyWindowAndAccessControlAreEnforced() {
    MessageQuery.Page empty = messageQuery.visiblePage(U002, CONVERSATION,
        OFFSET_2027_FROM, OFFSET_2027_TO, null, 100);
    assertThat(empty.items()).isEmpty();
    assertThat(empty.hasMore()).isFalse();
    assertThat(empty.nextCursor()).isNull();

    assertThat(business(() -> messageQuery.visiblePage(U020, CONVERSATION, FROM, TO, null, 100)).code())
        .isEqualTo(ErrorCode.NOT_FOUND);
    assertThat(business(() -> messageQuery.visiblePage(U002, 999L, FROM, TO, null, 100)).code())
        .isEqualTo(ErrorCode.NOT_FOUND);
    assertThat(business(() -> messageQuery.visiblePage(SA01, CONVERSATION, FROM, TO, null, 100)).code())
        .isEqualTo(ErrorCode.FORBIDDEN);
    assertThat(business(() -> messageQuery.visiblePage(U019, CONVERSATION, FROM, TO, null, 100)).code())
        .isEqualTo(ErrorCode.AUTH_ACCOUNT_DISABLED);
  }

  @Test
  void cursorIsBoundReplayableRejectsTamperingAndRevocation() {
    MessageQuery.Page first = messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, null, 100);
    String cursor = first.nextCursor();
    assertThat(cursor).isNotBlank();

    MessageQuery.Page replayOne = messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, cursor, 100);
    MessageQuery.Page replayTwo = messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, cursor, 100);
    assertThat(ids(replayOne)).isEqualTo(ids(replayTwo));
    assertThat(replayOne.nextCursor()).isEqualTo(replayTwo.nextCursor());
    assertThat(ids(replayOne)).doesNotContainAnyElementsOf(ids(first)).hasSize(100);

    String tampered = cursor.substring(0, cursor.length() - 1)
        + (cursor.endsWith("A") ? "B" : "A");
    assertThat(business(() -> messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, tampered, 100)).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(business(() -> messageQuery.visiblePage(U008, CONVERSATION, FROM, TO, cursor, 100)).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(business(() -> messageQuery.visiblePage(U002, 4L, FROM, TO, cursor, 100)).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(business(() -> messageQuery.visiblePage(U002, CONVERSATION, FROM, TO.plusDays(1), cursor, 100)).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(business(() -> messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, cursor, 101)).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);

    jdbc.update("UPDATE iam_user SET status = 'DISABLED' WHERE id = 2");
    assertThat(business(() -> messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, cursor, 100)).code())
        .isEqualTo(ErrorCode.AUTH_ACCOUNT_DISABLED);
    jdbc.update("UPDATE iam_user SET status = 'ACTIVE' WHERE id = 2");

    jdbc.update("DELETE FROM chat_conversation_member WHERE conversation_id = 5 AND user_id = 2");
    assertThat(business(() -> messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, cursor, 100)).code())
        .isEqualTo(ErrorCode.NOT_FOUND);
    assertThat(business(() -> messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, null, 100)).code())
        .isEqualTo(ErrorCode.NOT_FOUND);
  }

  @Test
  void snapshotExcludesMessagesInsertedAfterFirstPage() {
    MessageQuery.Page first = messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, null, 100);
    jdbc.update("INSERT INTO chat_message (id, code, conversation_id, sender_id, content, sent_at) "
        + "VALUES (?,?,?,?,?,?)", 500000L, "MA500000", CONVERSATION, 2L, "快照后新增",
        LocalDateTime.of(2026, 11, 30, 23, 59));
    jdbc.update("INSERT INTO chat_message (id, code, conversation_id, sender_id, content, sent_at) "
        + "VALUES (?,?,?,?,?,?)", 500001L, "MA500001", CONVERSATION, 8L, "快照后新增2",
        LocalDateTime.of(2026, 11, 30, 23, 59, 1));

    List<Long> ids = new ArrayList<>(ids(first));
    String cursor = first.nextCursor();
    while (cursor != null) {
      MessageQuery.Page page =
          messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, cursor, 100);
      ids.addAll(ids(page));
      cursor = page.nextCursor();
    }
    assertThat(ids).hasSize(1500).doesNotHaveDuplicates();
    assertThat(ids).doesNotContain(500000L, 500001L);
  }

  @Test
  void concurrentSendsDuringPagingAreExcludedFromFirstPageSnapshot() throws Exception {
    MessageQuery.Page first = messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, null, 100);
    List<Long> sentIds = new CopyOnWriteArrayList<>();
    AtomicReference<Throwable> failure = new AtomicReference<>();
    CountDownLatch firstSent = new CountDownLatch(1);
    ExecutorService pool = Executors.newSingleThreadExecutor();
    Future<?> sender = pool.submit(() -> {
      for (int i = 0; i < 20; i++) {
        try {
          MessageCommand.Result result = messageCommand.send(U002, new MessageCommand.Send(
              CONVERSATION, "并发新增-" + i, null, Set.of(), null, "chat"));
          sentIds.add(result.message().id());
          firstSent.countDown();
          Thread.sleep(15L);
        } catch (Throwable ex) {
          failure.set(ex);
          firstSent.countDown();
          return;
        }
      }
    });
    try {
      assertThat(firstSent.await(15, TimeUnit.SECONDS)).isTrue();
      List<Long> collected = new ArrayList<>(ids(first));
      String cursor = first.nextCursor();
      while (cursor != null) {
        Thread.sleep(5L);
        MessageQuery.Page page =
            messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, cursor, 50);
        collected.addAll(ids(page));
        cursor = page.nextCursor();
      }
      sender.get(30, TimeUnit.SECONDS);
      assertThat(failure.get()).isNull();
      assertThat(sentIds).hasSize(20);
      assertThat(collected).hasSize(1500).doesNotHaveDuplicates();
      assertThat(collected).doesNotContainAnyElementsOf(sentIds);
      assertThat(jdbc.queryForObject(
          "SELECT COUNT(*) FROM chat_message WHERE conversation_id = 5", Long.class)).isEqualTo(1520);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void lateCommittingMessageIsIncludedWhenItCommitsBeforeSnapshotLock() throws Exception {
    long lateId = 500100L;
    Connection sender = dataSource.getConnection();
    CountDownLatch committed = new CountDownLatch(1);
    Thread releaser = null;
    try {
      sender.setAutoCommit(false);
      try (Statement statement = sender.createStatement()) {
        try (ResultSet locked = statement.executeQuery(
            "SELECT id FROM chat_conversation WHERE id = 5 FOR UPDATE")) {
          assertThat(locked.next()).isTrue();
        }
        statement.executeUpdate("INSERT INTO chat_message "
            + "(id, code, conversation_id, sender_id, content, sent_at) VALUES "
            + "(500100, 'MA500100', 5, 2, '迟提交消息', '2026-11-30 23:59:00')");
      }
      releaser = new Thread(() -> {
        try {
          Thread.sleep(400L);
          sender.commit();
        } catch (Exception ex) {
          throw new IllegalStateException(ex);
        } finally {
          committed.countDown();
        }
      }, "late-commit-releaser");
      releaser.start();

      long startedNanos = System.nanoTime();
      MessageQuery.Page page = messageQuery.visiblePage(U002, CONVERSATION, FROM, TO, null, 100);
      long elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L;

      assertThat(committed.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(elapsedMs).as("首读应等待会话锁释放后才取得快照").isGreaterThanOrEqualTo(250L);
      assertThat(page.items()).hasSize(100);
      assertThat(page.items().get(0).id()).isEqualTo(lateId);
      assertThat(page.items().get(0).content()).isEqualTo("迟提交消息");
      assertThat(page.hasMore()).isTrue();
    } finally {
      if (releaser != null) {
        releaser.join(3000L);
      }
      try {
        if (!sender.getAutoCommit()) {
          sender.rollback();
        }
      } catch (Exception ignored) {
        // 测试清理
      }
      sender.close();
    }
  }

  @Test
  void snapshotQueryUsesConversationTimeIndex() {
    LocalDateTime anchor = BASE_SENT_AT.plusSeconds(300);
    List<Map<String, Object>> plan = jdbc.queryForList(
        "EXPLAIN SELECT id, code, conversation_id, sender_id, content, sent_at, "
            + "reply_to_message_id, created_at FROM chat_message "
            + "FORCE INDEX (idx_chat_message_conversation_time) "
            + "WHERE conversation_id = ? AND id <= ? AND sent_at >= ? AND sent_at < ? "
            + "AND (sent_at, id) < (?, ?) ORDER BY sent_at DESC, id DESC LIMIT ?",
        5L, 200000L, BASE_SENT_AT, LocalDateTime.of(2026, 12, 1, 0, 0), anchor, 100000L, 101);
    String text = plan.toString();
    System.out.println("SNAPSHOT_PAGE_EXPLAIN=" + text);
    assertThat(text).contains("key=idx_chat_message_conversation_time");
    assertThat(text).doesNotContain("key=PRIMARY");
    assertThat(plan).isNotEmpty();
  }

  private static final OffsetDateTime OFFSET_2027_FROM =
      OffsetDateTime.of(2027, 1, 1, 0, 0, 0, 0, ZoneOffset.ofHours(8));
  private static final OffsetDateTime OFFSET_2027_TO =
      OffsetDateTime.of(2027, 2, 1, 0, 0, 0, 0, ZoneOffset.ofHours(8));

  private static long messageId(int i) {
    return 100000L + i * 13L;
  }

  private static LocalDateTime sentAt(int i) {
    return BASE_SENT_AT.plusSeconds(i / 3);
  }

  private static String contentFor(int i) {
    long id = messageId(i);
    return i % 100 == 0 ? "长文消息-" + id + "-" + "全文".repeat(300) : "Iter3 消息 " + id;
  }

  private static List<Long> ids(MessageQuery.Page page) {
    return page.items().stream().map(MessageQuery.Message::id).collect(Collectors.toList());
  }

  private static BusinessException business(ThrowingCallable call) {
    try {
      call.call();
      throw new AssertionError("应抛出 BusinessException");
    } catch (BusinessException ex) {
      return ex;
    } catch (Throwable ex) {
      throw new AssertionError(ex);
    }
  }
}
