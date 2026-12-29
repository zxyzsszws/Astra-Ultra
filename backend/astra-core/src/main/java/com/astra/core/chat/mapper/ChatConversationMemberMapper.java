package com.astra.core.chat.mapper;

import com.astra.core.chat.entity.ChatConversationMember;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChatConversationMemberMapper extends BaseMapper<ChatConversationMember> {
  @Select("SELECT COUNT(*) FROM chat_conversation_member WHERE conversation_id = #{conversationId} "
      + "AND user_id = #{userId}")
  int countMembership(long conversationId, long userId);
}
