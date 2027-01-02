package com.astra.agent.approval;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("agent_tool_approval")
public class ToolApprovalEntity {
  @TableId(type = IdType.AUTO)
  private Long id;
  @TableField("tool_call_id")
  private Long toolCallId;
  @TableField("user_id")
  private Long userId;
  @TableField("decision")
  private String decision;
  @TableField("approved_arguments")
  private String approvedArguments;
  public String getApprovedArguments() { return approvedArguments; }
  public void setApprovedArguments(String value) { approvedArguments = value; }
  @TableField("decided_at")
  private LocalDateTime decidedAt;
  @TableField("expires_at")
  private LocalDateTime expiresAt;
  @TableField("note")
  private String note;
  @TableField("created_at")
  private LocalDateTime createdAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getToolCallId() { return toolCallId; }
  public void setToolCallId(Long toolCallId) { this.toolCallId = toolCallId; }
  public Long getUserId() { return userId; }
  public void setUserId(Long userId) { this.userId = userId; }
  public String getDecision() { return decision; }
  public void setDecision(String decision) { this.decision = decision; }
  public LocalDateTime getDecidedAt() { return decidedAt; }
  public void setDecidedAt(LocalDateTime decidedAt) { this.decidedAt = decidedAt; }
  public LocalDateTime getExpiresAt() { return expiresAt; }
  public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
  public String getNote() { return note; }
  public void setNote(String note) { this.note = note; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
