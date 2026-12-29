package com.astra.core.chat.mapper;

import com.astra.core.chat.entity.ChatConversation;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChatConversationMapper extends BaseMapper<ChatConversation> {
  /** 按会话行加锁，串行同一会话的消息发送与去重判断（技术方案 §3.4）。 */
  @Select("SELECT * FROM chat_conversation WHERE id = #{id} FOR UPDATE")
  ChatConversation lockById(Long id);
}
