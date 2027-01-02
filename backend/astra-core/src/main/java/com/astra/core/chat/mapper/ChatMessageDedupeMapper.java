package com.astra.core.chat.mapper;

import com.astra.core.chat.entity.ChatMessageDedupe;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChatMessageDedupeMapper extends BaseMapper<ChatMessageDedupe> {
  /**
   * 去重记录查询：不使用 FOR UPDATE。空表或未命中键时锁定读会在共享唯一索引上取得 gap lock，
   * 跨会话发送会因间隙锁与插入意向锁竞争产生 1213；锁会话后的可见性由发送事务的快照保证。
   */
  @Select("SELECT * FROM chat_message_dedupe WHERE sender_id = #{senderId} "
      + "AND conversation_id = #{conversationId} AND client_key_hash = #{clientKeyHash} "
      + "ORDER BY id DESC LIMIT 1")
  ChatMessageDedupe findByClientKey(@Param("senderId") long senderId,
                                    @Param("conversationId") long conversationId,
                                    @Param("clientKeyHash") String clientKeyHash);

  /** BR-13 内容窗口查询；查询本桶及上一桶，调用方再按 created_at 校验实际时间差。 */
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
