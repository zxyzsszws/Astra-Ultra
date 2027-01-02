package com.astra.agent.session;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AgentSessionMapper extends BaseMapper<AgentSessionEntity> {
  @org.apache.ibatis.annotations.Select("""
      SELECT id FROM agent_session FORCE INDEX (idx_agent_session_user_time)
      WHERE user_id = #{userId} ORDER BY updated_at, id FOR UPDATE
      """)
  java.util.List<Long> lockUserSessions(long userId);
}
