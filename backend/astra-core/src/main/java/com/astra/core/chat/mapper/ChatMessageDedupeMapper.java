package com.astra.core.chat.mapper;

import com.astra.core.chat.entity.ChatMessageDedupe;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChatMessageDedupeMapper extends BaseMapper<ChatMessageDedupe> {
  @Select("SELECT * FROM chat_message_dedupe WHERE sender_id = #{senderId} "
      + "AND conversation_id = #{conversationId} AND client_key_hash = #{clientKeyHash} "
      + "ORDER BY id DESC LIMIT 1")
  ChatMessageDedupe findByClientKey(@Param("senderId") long senderId,
                                    @Param("conversationId") long conversationId,
                                    @Param("clientKeyHash") String clientKeyHash);

  @Select("SELECT * FROM chat_message_dedupe WHERE sender_id = #{senderId} "
      + "AND conversation_id = #{conversationId} AND reply_to_message_id = #{replyToMessageId} "
      + "AND content_hash = #{contentHash} AND dedupe_bucket IN (#{bucket}, #{previousBucket}) "
      + "ORDER BY id DESC")
  List<ChatMessageDedupe> findInWindow(@Param("senderId") long senderId,
                                       @Param("conversationId") long conversationId,
                                       @Param("replyToMessageId") long replyToMessageId,
                                       @Param("contentHash") String contentHash,
                                       @Param("bucket") long bucket,
                                       @Param("previousBucket") long previousBucket);
}
