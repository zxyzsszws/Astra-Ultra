package com.astra.core.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** chat_conversation 表实体。conversation_type 为 String（DIRECT/GROUP）。 */
@TableName("chat_conversation")
public class ChatConversation {
  @TableId(type = IdType.AUTO)
  private Long id;
  private String code;
  private String conversationType;
  private String name;
  private String directKey;
  private Long createdBy;
  private LocalDateTime lastMessageAt;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getCode() { return code; }
  public void setCode(String code) { this.code = code; }
  public String getConversationType() { return conversationType; }
  public void setConversationType(String conversationType) { this.conversationType = conversationType; }
  public String getName() { return name; }
  public void setName(String name) { this.name = name; }
  public String getDirectKey() { return directKey; }
  public void setDirectKey(String directKey) { this.directKey = directKey; }
  public Long getCreatedBy() { return createdBy; }
  public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
  public LocalDateTime getLastMessageAt() { return lastMessageAt; }
  public void setLastMessageAt(LocalDateTime lastMessageAt) { this.lastMessageAt = lastMessageAt; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
