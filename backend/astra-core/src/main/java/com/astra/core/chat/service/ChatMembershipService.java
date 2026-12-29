package com.astra.core.chat.service;

import com.astra.core.chat.entity.ChatConversationMember;
import com.astra.core.chat.mapper.ChatConversationMemberMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 会话成员资格查询（读写权限唯一依据，BR-02）。 */
@Component
public class ChatMembershipService {
  private final ChatConversationMemberMapper members;

  public ChatMembershipService(ChatConversationMemberMapper members) {
    this.members = members;
  }

  public Set<Long> conversationIdsOf(long userId) {
    return members.selectList(new LambdaQueryWrapper<ChatConversationMember>()
            .select(ChatConversationMember::getConversationId)
            .eq(ChatConversationMember::getUserId, userId))
        .stream().map(ChatConversationMember::getConversationId)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  public boolean isMember(long conversationId, long userId) {
    return members.countMembership(conversationId, userId) > 0;
  }

  public List<Long> memberUserIds(long conversationId) {
    return members.selectList(new LambdaQueryWrapper<ChatConversationMember>()
            .select(ChatConversationMember::getUserId)
            .eq(ChatConversationMember::getConversationId, conversationId)
            .orderByAsc(ChatConversationMember::getUserId))
        .stream().map(ChatConversationMember::getUserId).toList();
  }

  public long memberCount(long conversationId) {
    return members.selectCount(new LambdaQueryWrapper<ChatConversationMember>()
        .eq(ChatConversationMember::getConversationId, conversationId));
  }
}
