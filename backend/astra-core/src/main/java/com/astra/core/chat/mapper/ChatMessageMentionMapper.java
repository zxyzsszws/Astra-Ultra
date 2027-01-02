package com.astra.core.chat.mapper;

import com.astra.core.chat.entity.ChatMessageMention;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChatMessageMentionMapper extends BaseMapper<ChatMessageMention> {
  /** 幂等回放读取原消息的提及；发送事务在会话锁后读取已提交视图，不在这里加锁。 */
  @Select("SELECT * FROM chat_message_mention WHERE message_id = #{messageId} ORDER BY id")
  List<ChatMessageMention> selectByMessageId(@Param("messageId") long messageId);
}
