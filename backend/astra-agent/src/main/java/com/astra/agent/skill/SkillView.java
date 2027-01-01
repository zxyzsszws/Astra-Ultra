package com.astra.agent.skill;

import com.astra.agent.tool.ToolName;
import java.time.OffsetDateTime;
import java.util.List;

/** API view matching OpenAPI Skill schema. */
public record SkillView(
    long id,
    String name,
    String description,
    String promptTemplate,
    List<ToolName> allowedTools,
    boolean enabled,
    UserBrief createdBy,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt) {
  public record UserBrief(long id, String name) {}
}
