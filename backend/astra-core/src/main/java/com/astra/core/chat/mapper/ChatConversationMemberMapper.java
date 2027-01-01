package com.astra.core.chat.mapper;

import com.astra.core.chat.entity.ChatConversationMember;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChatConversationMemberMapper extends BaseMapper<ChatConversationMember> {
  @Select("SELECT COUNT(*) FROM chat_conversation_member WHERE conversation_id = #{conversationId} "
      + "AND user_id = #{userId}")
  int countMembership(long conversationId, long userId);

  record DirectPeer(long conversationId, String name) {}

  // 保留所有成员参与计数，避免停用或管理员账号被过滤后把异常多人会话误判成单聊。
  @Select("""
      <script>
      SELECT m.conversation_id, MAX(u.name) AS name
      FROM chat_conversation_member m
      LEFT JOIN iam_user u ON u.id = m.user_id AND m.user_id != #{viewerId}
          AND u.status = 'ACTIVE' AND u.role != 'ADMIN'
      WHERE m.conversation_id IN
        <foreach collection="directIds" item="id" open="(" separator="," close=")">#{id}</foreach>
      GROUP BY m.conversation_id
      HAVING COUNT(*) = 2 AND SUM(m.user_id = #{viewerId}) = 1
      </script>
      """)
  List<DirectPeer> findDirectPeers(@Param("viewerId") long viewerId,
                                   @Param("directIds") List<Long> directIds);
}
