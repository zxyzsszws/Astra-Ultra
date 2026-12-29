package com.astra.core.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** chat_message_mention 表实体。 */
@TableName("chat_message_mention")
public class ChatMessageMention {
  @TableId(type = IdType.AUTO)
  private Long id;
  private Long messageId;
  private Long mentionedUserId;
  private LocalDateTime createdAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getMessageId() { return messageId; }
  public void setMessageId(Long messageId) { this.messageId = messageId; }
  public Long getMentionedUserId() { return mentionedUserId; }
  public void setMentionedUserId(Long mentionedUserId) { this.mentionedUserId = mentionedUserId; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
