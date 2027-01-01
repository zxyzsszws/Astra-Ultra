package com.astra.agent.tool;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Reference returned to the model/UI. eventId is only set for TASK references. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ToolReference(Long eventId, ToolRefType type, long id, String code) {
  public ToolReference {
    if (type == null) {
      throw new IllegalArgumentException("type is required");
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
