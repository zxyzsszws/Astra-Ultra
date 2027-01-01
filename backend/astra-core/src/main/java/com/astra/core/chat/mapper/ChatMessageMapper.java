package com.astra.core.chat.mapper;

import com.astra.core.chat.entity.ChatMessage;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessage> {
  /** 会话当前已提交的最大消息 ID（快照上界，首读在会话锁内调用）。 */
  @Select("SELECT MAX(id) FROM chat_message WHERE conversation_id = #{conversationId}")
  Long selectMaxId(@Param("conversationId") long conversationId);

  /** 会话锁后的当前读：引用校验与幂等回放需看到外层旧快照之后提交的原消息。 */
  @Select("SELECT * FROM chat_message WHERE id = #{id} FOR SHARE")
  ChatMessage selectByIdForShare(@Param("id") long id);

  /**
   * 稳定快照分页查询：限定会话、快照上界与时间窗，按 (sent_at DESC, id DESC) 严格从锚点之后读取。
   * 复用 idx_chat_message_conversation_time(conversation_id, sent_at, id)；fetchLimit 为 limit + 1
   * 用于判断 hasMore。
   */
  @Select("""
      <script>
      SELECT id, code, conversation_id, sender_id, content, sent_at, reply_to_message_id, created_at
      FROM chat_message FORCE INDEX (idx_chat_message_conversation_time)
      WHERE conversation_id = #{conversationId}
        AND id &lt;= #{upperBound}
        <if test="from != null"> AND sent_at &gt;= #{from} </if>
        <if test="to != null"> AND sent_at &lt; #{to} </if>
        <if test="anchorSentAt != null">
          AND (sent_at, id) &lt; (#{anchorSentAt}, #{anchorId})
        </if>
      ORDER BY sent_at DESC, id DESC
      LIMIT #{fetchLimit}
      </script>
      """)
  List<ChatMessage> selectSnapshotPage(@Param("conversationId") long conversationId,
                                       @Param("upperBound") long upperBound,
                                       @Param("from") LocalDateTime from,
                                       @Param("to") LocalDateTime to,
                                       @Param("anchorSentAt") LocalDateTime anchorSentAt,
                                       @Param("anchorId") long anchorId,
                                       @Param("fetchLimit") int fetchLimit);
}
