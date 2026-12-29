package com.astra.core.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** chat_message_dedupe 表实体（V2 后含 intent_hash / client_key_hash）。 */
@TableName("chat_message_dedupe")
public class ChatMessageDedupe {
  @TableId(type = IdType.AUTO)
  private Long id;
  private Long senderId;
  private Long conversationId;
  private Long replyToMessageId;
  private String contentHash;
  private Long dedupeBucket;
  private Long messageId;
  private String intentHash;
  private String clientKeyHash;
  private LocalDateTime createdAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getSenderId() { return senderId; }
  public void setSenderId(Long senderId) { this.senderId = senderId; }
  public Long getConversationId() { return conversationId; }
  public void setConversationId(Long conversationId) { this.conversationId = conversationId; }
  public Long getReplyToMessageId() { return replyToMessageId; }
  public void setReplyToMessageId(Long replyToMessageId) { this.replyToMessageId = replyToMessageId; }
  public String getContentHash() { return contentHash; }
  public void setContentHash(String contentHash) { this.contentHash = contentHash; }
  public Long getDedupeBucket() { return dedupeBucket; }
  public void setDedupeBucket(Long dedupeBucket) { this.dedupeBucket = dedupeBucket; }
  public Long getMessageId() { return messageId; }
  public void setMessageId(Long messageId) { this.messageId = messageId; }
  public String getIntentHash() { return intentHash; }
  public void setIntentHash(String intentHash) { this.intentHash = intentHash; }
  public String getClientKeyHash() { return clientKeyHash; }
  public void setClientKeyHash(String clientKeyHash) { this.clientKeyHash = clientKeyHash; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
