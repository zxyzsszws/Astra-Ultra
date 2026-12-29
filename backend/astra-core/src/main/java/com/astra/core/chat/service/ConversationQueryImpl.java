package com.astra.core.chat.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.ConversationQuery;
import com.astra.core.chat.entity.ChatConversation;
import com.astra.core.chat.mapper.ChatConversationMapper;
import com.astra.core.identity.service.IdentityAccessService;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * ConversationQuery 生产实现：管理员不可进入业务会话（403）；非成员/不存在统一 404（不泄露存在性）。
 */
@Service
public class ConversationQueryImpl implements ConversationQuery {
  private final ChatConversationMapper conversations;
  private final ChatMembershipService membership;
  private final IdentityAccessService access;

  public ConversationQueryImpl(ChatConversationMapper conversations,
                               ChatMembershipService membership, IdentityAccessService access) {
    this.conversations = conversations;
    this.membership = membership;
    this.access = access;
  }

  @Override
  public Set<Long> visibleConversationIds(CurrentUser actor) {
    CurrentUser active = access.requireActiveUser(actor);
    if (active.role() == CurrentUser.Role.ADMIN) {
      return Set.of();
    }
    return membership.conversationIdsOf(active.userId());
  }

  @Override
  public Conversation requireReadable(CurrentUser actor, long conversationId) {
    return requireMember(actor, conversationId);
  }

  @Override
  public Conversation requireWritable(CurrentUser actor, long conversationId) {
    return requireMember(actor, conversationId);
  }

  private Conversation requireMember(CurrentUser actor, long conversationId) {
    CurrentUser active = access.requireBusinessUser(actor);
    ChatConversation row = conversations.selectById(conversationId);
    if (row == null || !membership.isMember(conversationId, active.userId())) {
      throw new BusinessException(ErrorCode.NOT_FOUND, "会话不存在或不可访问");
    }
    return new Conversation(row.getId(), row.getCode(), row.getName() == null ? "" : row.getName());
  }
}
