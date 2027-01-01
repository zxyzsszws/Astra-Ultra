package com.astra.agent.skill;

import com.astra.agent.tool.ToolName;
import java.time.OffsetDateTime;
import java.util.List;

public record Skill(
    long id,
    String name,
    String description,
    String promptTemplate,
    List<ToolName> allowedTools,
    boolean enabled,
    Long createdBy,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt) {
  public Skill {
    allowedTools = allowedTools == null ? List.of() : List.copyOf(allowedTools);
  }

  public Skill withId(long value) {
    return new Skill(value, name, description, promptTemplate, allowedTools, enabled, createdBy,
        createdAt, updatedAt);
  }
}
