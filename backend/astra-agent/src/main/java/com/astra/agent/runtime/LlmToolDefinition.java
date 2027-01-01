package com.astra.agent.runtime;

import java.util.Map;

/** Declaration of a registered tool exposed to the model. */
public record LlmToolDefinition(String name, String description, Map<String, Object> inputSchema) {
  public LlmToolDefinition {
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("tool name is required");
    }
    if (description == null) {
      description = "";
    }
    if (inputSchema == null) {
      throw new IllegalArgumentException("inputSchema is required");
    }
    inputSchema = Map.copyOf(inputSchema);
  }
}
