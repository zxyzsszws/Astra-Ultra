package com.astra.core.audit.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** audit_log 表实体（只追加；result 为 String：SUCCESS/FAILED/DENIED）。 */
@TableName("audit_log")
public class AuditLog {
  @TableId(type = IdType.AUTO)
  private Long id;
  private LocalDateTime occurredAt;
  private Long actorId;
  private String actionType;
  private String targetType;
  private Long targetId;
  private String targetCode;
  private String summary;
  private String result;
  private String requestId;
  private String detail;
  private LocalDateTime createdAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public LocalDateTime getOccurredAt() { return occurredAt; }
  public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
  public Long getActorId() { return actorId; }
  public void setActorId(Long actorId) { this.actorId = actorId; }
  public String getActionType() { return actionType; }
  public void setActionType(String actionType) { this.actionType = actionType; }
  public String getTargetType() { return targetType; }
  public void setTargetType(String targetType) { this.targetType = targetType; }
  public Long getTargetId() { return targetId; }
  public void setTargetId(Long targetId) { this.targetId = targetId; }
  public String getTargetCode() { return targetCode; }
  public void setTargetCode(String targetCode) { this.targetCode = targetCode; }
  public String getSummary() { return summary; }
  public void setSummary(String summary) { this.summary = summary; }
  public String getResult() { return result; }
  public void setResult(String result) { this.result = result; }
  public String getRequestId() { return requestId; }
  public void setRequestId(String requestId) { this.requestId = requestId; }
  public String getDetail() { return detail; }
  public void setDetail(String detail) { this.detail = detail; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
