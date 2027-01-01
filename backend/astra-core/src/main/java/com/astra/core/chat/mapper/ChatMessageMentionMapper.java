package com.astra.core.chat.mapper;

import com.astra.core.chat.entity.ChatMessageMention;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChatMessageMentionMapper extends BaseMapper<ChatMessageMention> {
  /** 会话锁后的当前读：幂等回放需看到先提交者的提及记录。 */
  @Select("SELECT * FROM chat_message_mention WHERE message_id = #{messageId} "
      + "ORDER BY id FOR SHARE")
  List<ChatMessageMention> selectByMessageIdForShare(@Param("messageId") long messageId);
}
