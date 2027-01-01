package com.astra.agent.runtime;

/** A complete assistant tool call in OpenAI-compatible message format. */
public record LlmToolCall(String id, String name, String argumentsJson) {
  public LlmToolCall {
    if (id == null || id.isBlank()) {
      throw new IllegalArgumentException("id is required");
    }
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("name is required");
    }
    argumentsJson = argumentsJson == null ? "{}" : argumentsJson;
  }
}
