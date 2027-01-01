-- Leave pre-upgrade decisions and pending proposals untouched.
ALTER TABLE agent_tool_approval
  ADD COLUMN approved_arguments JSON NULL COMMENT '本人确认的完整规范化参数；历史审批不回填' AFTER decision;
