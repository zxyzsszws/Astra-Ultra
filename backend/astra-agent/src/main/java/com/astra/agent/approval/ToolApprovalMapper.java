package com.astra.agent.approval;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ToolApprovalMapper extends BaseMapper<ToolApprovalEntity> {
  @Delete("DELETE FROM agent_tool_approval WHERE tool_call_id IN "
      + "(SELECT id FROM agent_tool_call WHERE run_id = #{runId})")
  int deleteByRunId(@Param("runId") long runId);
}
