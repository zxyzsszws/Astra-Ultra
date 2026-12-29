package com.astra.core.identity.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** iam_user 表实体。枚举列（role/status）用 String 承载，避免 MyBatis 枚举处理器差异。 */
@TableName("iam_user")
public class IamUser {
  @TableId(type = IdType.AUTO)
  private Long id;
  private String account;
  private String passwordHash;
  private String name;
  private Long departmentId;
  private String position;
  private String role;
  private String status;
  private Long leaderId;
  private Boolean isBuiltin;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getAccount() { return account; }
  public void setAccount(String account) { this.account = account; }
  public String getPasswordHash() { return passwordHash; }
  public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
  public String getName() { return name; }
  public void setName(String name) { this.name = name; }
  public Long getDepartmentId() { return departmentId; }
  public void setDepartmentId(Long departmentId) { this.departmentId = departmentId; }
  public String getPosition() { return position; }
  public void setPosition(String position) { this.position = position; }
  public String getRole() { return role; }
  public void setRole(String role) { this.role = role; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getLeaderId() { return leaderId; }
  public void setLeaderId(Long leaderId) { this.leaderId = leaderId; }
  public Boolean getIsBuiltin() { return isBuiltin; }
  public void setIsBuiltin(Boolean isBuiltin) { this.isBuiltin = isBuiltin; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
