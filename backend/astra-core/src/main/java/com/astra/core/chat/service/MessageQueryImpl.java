package com.astra.core.chat.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.MessageQuery;
import com.astra.core.chat.entity.ChatMessage;
import com.astra.core.chat.mapper.ChatConversationMapper;
import com.astra.core.chat.mapper.ChatMessageMapper;
import com.astra.core.config.JwtProperties;
import com.astra.core.identity.service.IdentityAccessService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * MessageQuery 生产实现：先按成员关系裁剪，再过滤/分页；「取最近 limit 条后按 id 升序返回」。
 * visiblePage 提供 Iter 3 的稳定快照分页：首读短事务内按发送同序锁会话行并取已提交上界，
 * 之后按 (sent_at DESC, id DESC) 严格从上一页尾之后读取。
 */
@Service
public class MessageQueryImpl implements MessageQuery {
  private static final int MAX_PAGE_SIZE = 100;

  private final ChatMessageMapper messages;
  private final ConversationQuery conversationQuery;
  private final ChatMembershipService membership;
  private final IdentityAccessService access;
  private final MessageAssembler assembler;
  private final ChatConversationMapper conversations;
  private final Environment environment;
  private final ObjectMapper json;
  private final TransactionTemplate snapshotTx;
  private volatile MessagePageCursorCodec cursorCodec;

  public MessageQueryImpl(ChatMessageMapper messages, ConversationQuery conversationQuery,
                          ChatMembershipService membership, IdentityAccessService access,
                          MessageAssembler assembler, ChatConversationMapper conversations,
                          PlatformTransactionManager transactionManager,
                          Environment environment, ObjectMapper json) {
    this.messages = messages;
    this.conversationQuery = conversationQuery;
    this.membership = membership;
    this.access = access;
    this.assembler = assembler;
    this.conversations = conversations;
    this.environment = environment;
    this.json = json;
    this.snapshotTx = new TransactionTemplate(transactionManager);
    this.snapshotTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  public Map<Long, Message> findVisible(CurrentUser actor, Set<Long> messageIds) {
    CurrentUser active = access.requireActiveUser(actor);
    if (active.role() == CurrentUser.Role.ADMIN || messageIds == null || messageIds.isEmpty()) {
      return Map.of();
    }
    Set<Long> visibleConversations = membership.conversationIdsOf(active.userId());
    List<ChatMessage> rows = new ArrayList<>();
    if (messageIds.size() > 1000) {
      List<Long> ordered = List.copyOf(messageIds);
      for (int from = 0; from < ordered.size(); from += 1000) {
        rows.addAll(messages.selectBatchIds(
            ordered.subList(from, Math.min(ordered.size(), from + 1000))));
      }
    } else {
      rows = messages.selectBatchIds(messageIds);
    }
    List<ChatMessage> visible = rows.stream()
        .filter(row -> visibleConversations.contains(row.getConversationId())).toList();
    List<Message> assembled = assembler.toApiMessages(visible);
    return assembled.stream().collect(java.util.stream.Collectors.toMap(
        Message::id, message -> message, (a, b) -> a, java.util.LinkedHashMap::new));
  }

  @Override
  public List<Message> visibleMessages(CurrentUser actor, long conversationId, Set<Long> messageIds,
                                       OffsetDateTime from, OffsetDateTime to, int limit) {
    conversationQuery.requireReadable(actor, conversationId);
    if (limit < 1 || limit > 100) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "消息条数必须在 1 到 100 之间");
    }
    if (from != null && to != null && from.isAfter(to)) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "时间范围无效");
    }
    LambdaQueryWrapper<ChatMessage> wrapper = new LambdaQueryWrapper<ChatMessage>()
        .eq(ChatMessage::getConversationId, conversationId);
    if (messageIds != null && !messageIds.isEmpty()) {
      wrapper.in(ChatMessage::getId, messageIds);
    }
    if (from != null) {
      wrapper.ge(ChatMessage::getSentAt, ChatTimes.toLocal(from));
    }
    if (to != null) {
      wrapper.lt(ChatMessage::getSentAt, ChatTimes.toLocal(to));
    }
    wrapper.orderByDesc(ChatMessage::getId).last("LIMIT " + limit);
    List<ChatMessage> rows = messages.selectList(wrapper);
    List<ChatMessage> ascending = new ArrayList<>(rows);
    java.util.Collections.reverse(ascending);
    return assembler.toApiMessages(ascending);
  }

  @Override
  public Page visiblePage(CurrentUser actor, long conversationId, OffsetDateTime fromInclusive,
                          OffsetDateTime toExclusive, String cursor, int limit) {
    CurrentUser active = access.requireBusinessUser(actor);
    if (limit < 1 || limit > MAX_PAGE_SIZE) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "消息条数必须在 1 到 100 之间");
    }
    if (fromInclusive != null && toExclusive != null && fromInclusive.isAfter(toExclusive)) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "时间范围无效");
    }
    LocalDateTime from = ChatTimes.toLocal(fromInclusive);
    LocalDateTime to = ChatTimes.toLocal(toExclusive);
    conversationQuery.requireReadable(active, conversationId);
    MessagePageCursorCodec cursorCodec = cursorCodec();

    long upperBound;
    LocalDateTime anchorSentAt = null;
    long anchorId = 0L;
    boolean hasCursor = cursor != null && !cursor.isBlank();
    if (hasCursor) {
      MessagePageCursorCodec.Payload payload = cursorCodec.decode(cursor);
      if (payload.actorId() != active.userId() || payload.conversationId() != conversationId
          || !Objects.equals(payload.from(), from == null ? null : from.toString())
          || !Objects.equals(payload.to(), to == null ? null : to.toString())) {
        throw new BusinessException(ErrorCode.BAD_REQUEST, "分页游标无效");
      }
      upperBound = payload.upperBound();
      anchorSentAt = LocalDateTime.parse(payload.anchorSentAt());
      anchorId = payload.anchorId();
    } else {
      Snapshot snapshot = snapshotTx.execute(status -> acquireSnapshot(conversationId));
      if (snapshot == null || snapshot.upperBound() <= 0) {
        return new Page(List.of(), null, false);
      }
      upperBound = snapshot.upperBound();
    }

    List<ChatMessage> fetched = messages.selectSnapshotPage(conversationId, upperBound, from, to,
        anchorSentAt, anchorId, limit + 1);
    boolean hasMore = fetched.size() > limit;
    List<ChatMessage> page = hasMore ? fetched.subList(0, limit) : fetched;
    String nextCursor = null;
    if (hasMore && !page.isEmpty()) {
      ChatMessage last = page.get(page.size() - 1);
      nextCursor = cursorCodec.encode(new MessagePageCursorCodec.Payload(
          MessagePageCursorCodec.SORT_VERSION, active.userId(), conversationId,
          from == null ? null : from.toString(), to == null ? null : to.toString(), upperBound,
          last.getSentAt().toString(), last.getId()));
    }
    return new Page(assembler.toApiMessages(page), nextCursor, hasMore);
  }

  /** 首读快照：与发送同序锁定会话行，在当前事务内读取已提交最大消息 ID，提交后立即释放锁。 */
  private Snapshot acquireSnapshot(long conversationId) {
    if (conversations.lockById(conversationId) == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND, "会话不存在或不可访问");
    }
    Long maxId = messages.selectMaxId(conversationId);
    return new Snapshot(maxId == null ? 0L : maxId);
  }

  /** 游标编解码器惰性创建：仅依赖 Environment 中的 astra.jwt.secret，不要求在受限测试上下文额外装配 Bean。 */
  private MessagePageCursorCodec cursorCodec() {
    MessagePageCursorCodec codec = cursorCodec;
    if (codec == null) {
      synchronized (this) {
        codec = cursorCodec;
        if (codec == null) {
          String secret = environment.getProperty("astra.jwt.secret");
          if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("astra.jwt.secret 未配置，无法生成或校验消息分页游标");
          }
          codec = new MessagePageCursorCodec(new JwtProperties(secret, 480), json);
          cursorCodec = codec;
        }
      }
    }
    return codec;
  }

  private record Snapshot(long upperBound) {}
}
