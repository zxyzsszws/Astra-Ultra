package com.astra.agent.tool;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Only the domain service can supply a visible parent event. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ToolReference(Long eventId, ToolRefType type, long id, String code) {
  public ToolReference {
    if (type == null) {
      throw new IllegalArgumentException("type is required");
    }
    if (type == ToolRefType.TASK && eventId == null || eventId != null && eventId <= 0) {
      throw new IllegalArgumentException("Invalid parent event");
    }
    if (id <= 0) {
      throw new IllegalArgumentException("id must be positive");
    }
    code = code == null ? "" : code;
  }

  public static ToolReference of(ToolRefType type, long id, String code) {
    return new ToolReference(null, type, id, code);
  }

  public static ToolReference task(long eventId, long taskId, String code) {
    return new ToolReference(eventId, ToolRefType.TASK, taskId, code);
  }
}
