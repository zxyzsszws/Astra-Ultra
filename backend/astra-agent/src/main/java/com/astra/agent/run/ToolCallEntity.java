package com.astra.agent.run;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("agent_tool_call")
public class ToolCallEntity {
  @TableId(type = IdType.AUTO)
  private Long id;
  @TableField("run_id")
  private Long runId;
  @TableField("tool_name")
  private String toolName;
  @TableField("arguments")
  private String arguments;
  @TableField("call_status")
  private String callStatus;
  @TableField("read_only")
  private Boolean readOnly;
  @TableField("result_summary")
  private String resultSummary;
  @TableField("result_data")
  private String resultData;
  @TableField("error_message")
  private String errorMessage;
  @TableField("created_at")
  private LocalDateTime createdAt;
  @TableField("started_at")
  private LocalDateTime startedAt;
  @TableField("ended_at")
  private LocalDateTime endedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getRunId() { return runId; }
  public void setRunId(Long runId) { this.runId = runId; }
  public String getToolName() { return toolName; }
  public void setToolName(String toolName) { this.toolName = toolName; }
  public String getArguments() { return arguments; }
  public void setArguments(String arguments) { this.arguments = arguments; }
  public String getCallStatus() { return callStatus; }
  public void setCallStatus(String callStatus) { this.callStatus = callStatus; }
  public Boolean getReadOnly() { return readOnly; }
  public void setReadOnly(Boolean readOnly) { this.readOnly = readOnly; }
  public String getResultSummary() { return resultSummary; }
  public void setResultSummary(String resultSummary) { this.resultSummary = resultSummary; }
  public String getResultData() { return resultData; }
  public void setResultData(String resultData) { this.resultData = resultData; }
  public String getErrorMessage() { return errorMessage; }
  public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getStartedAt() { return startedAt; }
  public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
  public LocalDateTime getEndedAt() { return endedAt; }
  public void setEndedAt(LocalDateTime endedAt) { this.endedAt = endedAt; }
}
