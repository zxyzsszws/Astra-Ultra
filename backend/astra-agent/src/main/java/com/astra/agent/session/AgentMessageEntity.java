package com.astra.agent.session;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("agent_message")
public class AgentMessageEntity {
  @TableId(type = IdType.AUTO)
  private Long id;
  @TableField("session_id")
  private Long sessionId;
  @TableField("message_role")
  private String messageRole;
  @TableField("message_content")
  private String messageContent;
  @TableField("context_refs")
  private String contextRefs;
  @TableField("created_at")
  private LocalDateTime createdAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getSessionId() { return sessionId; }
  public void setSessionId(Long sessionId) { this.sessionId = sessionId; }
  public String getMessageRole() { return messageRole; }
  public void setMessageRole(String messageRole) { this.messageRole = messageRole; }
  public String getMessageContent() { return messageContent; }
  public void setMessageContent(String messageContent) { this.messageContent = messageContent; }
  public String getContextRefs() { return contextRefs; }
  public void setContextRefs(String contextRefs) { this.contextRefs = contextRefs; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
