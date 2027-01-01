package com.astra.agent.skill;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("agent_skill")
public class SkillEntity {
  @TableId(type = IdType.AUTO)
  private Long id;
  @TableField("name")
  private String name;
  @TableField("description")
  private String description;
  @TableField("prompt_template")
  private String promptTemplate;
  @TableField("allowed_tools")
  private String allowedTools;
  @TableField("enabled")
  private Boolean enabled;
  @TableField("created_by")
  private Long createdBy;
  @TableField("created_at")
  private LocalDateTime createdAt;
  @TableField("updated_at")
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getName() { return name; }
  public void setName(String name) { this.name = name; }
  public String getDescription() { return description; }
  public void setDescription(String description) { this.description = description; }
  public String getPromptTemplate() { return promptTemplate; }
  public void setPromptTemplate(String promptTemplate) { this.promptTemplate = promptTemplate; }
  public String getAllowedTools() { return allowedTools; }
  public void setAllowedTools(String allowedTools) { this.allowedTools = allowedTools; }
  public Boolean getEnabled() { return enabled; }
  public void setEnabled(Boolean enabled) { this.enabled = enabled; }
  public Long getCreatedBy() { return createdBy; }
  public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
