package com.astra.core.chat.service;

import com.astra.core.chat.entity.ChatMessage;
import com.astra.core.chat.entity.ChatMessageDedupe;
import com.astra.core.chat.entity.ChatMessageMention;
import com.astra.core.chat.mapper.ChatMessageDedupeMapper;
import com.astra.core.chat.mapper.ChatMessageMapper;
import com.astra.core.chat.mapper.ChatMessageMentionMapper;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 发送请求锁会话后的去重/回放/引用可见性读取。
 *
 * <p>独立发送在会话锁后建立 REPEATABLE-READ 快照，普通读即可看到先提交者；若发送加入调用方
 * 外层事务（如 Workbench），外层快照可能早于先提交者，需用独立的短只读事务取得锁后已提交视图。
 * 这里不再对共享的 chat_message_dedupe 使用 FOR UPDATE：空表/未命中键时 InnoDB 会对
 * uk_chat_dedupe_client 的 supremum 间隙或稀疏间隙加 X 锁，跨会话事务仍会在共享索引上
 * 形成间隙锁与插入意向锁死锁。写入仍留在调用方事务，不在此读取事务内完成。
 */
@Component
public class MessageSendVisibilityReader {
  private final ChatMessageDedupeMapper dedupes;
  private final ChatMessageMapper messages;
  private final ChatMessageMentionMapper mentions;

  public MessageSendVisibilityReader(ChatMessageDedupeMapper dedupes, ChatMessageMapper messages,
                                     ChatMessageMentionMapper mentions) {
    this.dedupes = dedupes;
    this.messages = messages;
    this.mentions = mentions;
  }

  public record Match(ChatMessageDedupe row, ChatMessage original, Set<Long> mentionIds) {}

  public record View(ChatMessage replyTarget, Match clientMatch, List<Match> windowMatches) {}

  /** 独立发送：锁会话后当前事务的快照已经刷新，普通读即可。 */
  @Transactional(propagation = Propagation.REQUIRED, readOnly = true)
  public View readInCurrentTransaction(long senderId, long conversationId, String clientKeyHash,
                                       long replyToMessageId, String contentHash, long bucket,
                                       long previousBucket) {
    return read(senderId, conversationId, clientKeyHash, replyToMessageId, contentHash,
        bucket, previousBucket);
  }

  /** 外层事务：用短只读事务取得锁后最新已提交的去重、原消息、提及和引用目标。 */
  @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
  public View readInFreshTransaction(long senderId, long conversationId, String clientKeyHash,
                                     long replyToMessageId, String contentHash, long bucket,
                                     long previousBucket) {
    return read(senderId, conversationId, clientKeyHash, replyToMessageId, contentHash,
        bucket, previousBucket);
  }

  private View read(long senderId, long conversationId, String clientKeyHash,
                    long replyToMessageId, String contentHash, long bucket, long previousBucket) {
    ChatMessage replyTarget = replyToMessageId == 0L ? null : messages.selectById(replyToMessageId);
    Match clientMatch = null;
    if (clientKeyHash != null) {
      ChatMessageDedupe row = dedupes.findByClientKey(senderId, conversationId, clientKeyHash);
      if (row != null) {
        clientMatch = match(row);
      }
    }
    List<Match> windowMatches = dedupes.findInWindow(senderId, conversationId, replyToMessageId,
        contentHash, bucket, previousBucket).stream().map(this::match).toList();
    return new View(replyTarget, clientMatch, windowMatches);
  }

  private Match match(ChatMessageDedupe row) {
    ChatMessage original = messages.selectById(row.getMessageId());
    Set<Long> mentionIds = original == null ? Set.of() : mentions.selectByMessageId(original.getId())
        .stream().map(ChatMessageMention::getMentionedUserId).collect(Collectors.toSet());
    return new Match(row, original, mentionIds);
  }
}
