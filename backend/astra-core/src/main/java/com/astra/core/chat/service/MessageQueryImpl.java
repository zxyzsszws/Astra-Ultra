package com.astra.core.chat.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.MessageQuery;
import com.astra.core.chat.entity.ChatMessage;
import com.astra.core.chat.mapper.ChatMessageMapper;
import com.astra.core.identity.service.IdentityAccessService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * MessageQuery 生产实现：先按成员关系裁剪，再过滤/分页；「取最近 limit 条后按 id 升序返回」。
 */
@Service
public class MessageQueryImpl implements MessageQuery {
  private final ChatMessageMapper messages;
  private final ConversationQuery conversationQuery;
  private final ChatMembershipService membership;
  private final IdentityAccessService access;
  private final MessageAssembler assembler;

  public MessageQueryImpl(ChatMessageMapper messages, ConversationQuery conversationQuery,
                          ChatMembershipService membership, IdentityAccessService access,
                          MessageAssembler assembler) {
    this.messages = messages;
    this.conversationQuery = conversationQuery;
    this.membership = membership;
    this.access = access;
    this.assembler = assembler;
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
}
