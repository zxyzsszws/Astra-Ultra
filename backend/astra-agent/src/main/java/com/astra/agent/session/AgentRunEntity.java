package com.astra.agent.session;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("agent_run")
public class AgentRunEntity {
  @TableId(type = IdType.AUTO)
  private Long id;
  @TableField("session_id")
  private Long sessionId;
  @TableField("user_id")
  private Long userId;
  @TableField("skill_id")
  private Long skillId;
  @TableField("run_status")
  private String runStatus;
  @TableField("input_message_id")
  private Long inputMessageId;
  @TableField("output_message_id")
  private Long outputMessageId;
  @TableField("context_refs")
  private String contextRefs;
  @TableField("step_count")
  private Integer stepCount;
  @TableField("error_code")
  private String errorCode;
  @TableField("error_message")
  private String errorMessage;
  @TableField("started_at")
  private LocalDateTime startedAt;
  @TableField("ended_at")
  private LocalDateTime endedAt;
  @TableField("created_at")
  private LocalDateTime createdAt;
  @TableField("updated_at")
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getSessionId() { return sessionId; }
  public void setSessionId(Long sessionId) { this.sessionId = sessionId; }
  public Long getUserId() { return userId; }
  public void setUserId(Long userId) { this.userId = userId; }
  public Long getSkillId() { return skillId; }
  public void setSkillId(Long skillId) { this.skillId = skillId; }
  public String getRunStatus() { return runStatus; }
  public void setRunStatus(String runStatus) { this.runStatus = runStatus; }
  public Long getInputMessageId() { return inputMessageId; }
  public void setInputMessageId(Long inputMessageId) { this.inputMessageId = inputMessageId; }
  public Long getOutputMessageId() { return outputMessageId; }
  public void setOutputMessageId(Long outputMessageId) { this.outputMessageId = outputMessageId; }
  public String getContextRefs() { return contextRefs; }
  public void setContextRefs(String contextRefs) { this.contextRefs = contextRefs; }
  public Integer getStepCount() { return stepCount; }
  public void setStepCount(Integer stepCount) { this.stepCount = stepCount; }
  public String getErrorCode() { return errorCode; }
  public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
  public String getErrorMessage() { return errorMessage; }
  public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
  public LocalDateTime getStartedAt() { return startedAt; }
  public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
  public LocalDateTime getEndedAt() { return endedAt; }
  public void setEndedAt(LocalDateTime endedAt) { this.endedAt = endedAt; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
