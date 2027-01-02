package com.astra.core.chat.service;

import com.astra.core.chat.entity.ChatMessage;
import com.astra.core.chat.entity.ChatMessageDedupe;
import com.astra.core.chat.entity.ChatMessageMention;
import com.astra.core.chat.mapper.ChatMessageDedupeMapper;
import com.astra.core.chat.mapper.ChatMessageMapper;
import com.astra.core.chat.mapper.ChatMessageMentionMapper;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.defaults.DefaultSqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransaction;
import org.springframework.stereotype.Component;

/**
 * 发送请求锁会话后的去重/回放/引用可见性读取。
 *
 * <p>独立发送在会话锁后建立 REPEATABLE-READ 快照，普通读即可看到先提交者；若发送加入调用方
 * 外层事务（如 Workbench），外层快照可能早于先提交者，需用独立的短只读事务取得锁后已提交视图。
 * 外层事务从独立的小型只读连接池取快照。读取使用普通 SELECT，避免共享去重索引上的间隙锁。
 * 快照连接在查询结束时归还。查询只访问已提交数据，不依赖应用池、会话行锁或外层事务提交，
 * 因此即使发送请求占满应用池，持有会话锁的事务仍能完成读取并继续执行。
 */
@Component
public class MessageSendVisibilityReader {
  private static final int MAX_SNAPSHOT_CONNECTIONS = 2;

  private final ChatMessageDedupeMapper dedupes;
  private final ChatMessageMapper messages;
  private final ChatMessageMentionMapper mentions;
  private final Configuration mybatis;
  private final HikariDataSource snapshotDataSource;

  public MessageSendVisibilityReader(ChatMessageDedupeMapper dedupes, ChatMessageMapper messages,
                                     ChatMessageMentionMapper mentions, HikariDataSource dataSource,
                                     SqlSessionFactory sessions) {
    this.dedupes = dedupes;
    this.messages = messages;
    this.mentions = mentions;
    this.mybatis = sessions.getConfiguration();
    this.snapshotDataSource = new HikariDataSource();
    dataSource.copyStateTo(snapshotDataSource);
    snapshotDataSource.setPoolName("MessageSendSnapshots");
    snapshotDataSource.setReadOnly(true);
    snapshotDataSource.setAutoCommit(false);
    snapshotDataSource.setMinimumIdle(0);
    snapshotDataSource.setMaximumPoolSize(MAX_SNAPSHOT_CONNECTIONS);
  }

  @PreDestroy
  void closeSnapshotDataSource() {
    snapshotDataSource.close();
  }

  public record Match(ChatMessageDedupe row, ChatMessage original, Set<Long> mentionIds) {}

  public record View(ChatMessage replyTarget, Match clientMatch, List<Match> windowMatches) {}

  /** 读取当前事务快照及本事务未提交的消息。 */
  public View readInCurrentTransaction(long senderId, long conversationId, String clientKeyHash,
                                       long replyToMessageId, String contentHash, long bucket,
                                       long previousBucket) {
    return read(dedupes, messages, mentions, senderId, conversationId, clientKeyHash,
        replyToMessageId, contentHash, bucket, previousBucket);
  }

  /** 外层事务：用短只读事务取得锁后最新已提交的去重、原消息、提及和引用目标。 */
  public View readInFreshTransaction(long senderId, long conversationId, String clientKeyHash,
                                     long replyToMessageId, String contentHash, long bucket,
                                     long previousBucket) {
    // 使用独立会话复用 Mapper，避免 Spring 把只读连接绑定到调用方的事务生命周期。
    JdbcTransaction transaction = new JdbcTransaction(snapshotDataSource, null, false);
    try (SqlSession session =
        new DefaultSqlSession(mybatis, mybatis.newExecutor(transaction, ExecutorType.SIMPLE))) {
      return read(session.getMapper(ChatMessageDedupeMapper.class),
          session.getMapper(ChatMessageMapper.class),
          session.getMapper(ChatMessageMentionMapper.class), senderId, conversationId,
          clientKeyHash, replyToMessageId, contentHash, bucket, previousBucket);
    }
  }

  private View read(ChatMessageDedupeMapper dedupes, ChatMessageMapper messages,
                    ChatMessageMentionMapper mentions, long senderId, long conversationId,
                    String clientKeyHash,
                    long replyToMessageId, String contentHash, long bucket, long previousBucket) {
    ChatMessage replyTarget = replyToMessageId == 0L ? null : messages.selectById(replyToMessageId);
    Match clientMatch = null;
    if (clientKeyHash != null) {
      ChatMessageDedupe row = dedupes.findByClientKey(senderId, conversationId, clientKeyHash);
      if (row != null) {
        clientMatch = match(row, messages, mentions);
      }
    }
    List<Match> windowMatches = dedupes.findInWindow(senderId, conversationId, replyToMessageId,
        contentHash, bucket, previousBucket).stream()
        .map(row -> match(row, messages, mentions)).toList();
    return new View(replyTarget, clientMatch, windowMatches);
  }

  private Match match(ChatMessageDedupe row, ChatMessageMapper messages,
                      ChatMessageMentionMapper mentions) {
    ChatMessage original = messages.selectById(row.getMessageId());
    Set<Long> mentionIds = original == null ? Set.of() : mentions.selectByMessageId(original.getId())
        .stream().map(ChatMessageMention::getMentionedUserId).collect(Collectors.toSet());
    return new Match(row, original, mentionIds);
  }
}
