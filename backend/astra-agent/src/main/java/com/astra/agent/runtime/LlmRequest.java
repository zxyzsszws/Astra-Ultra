package com.astra.agent.runtime;

import java.util.List;

/**
 * One model call. Connection details and the API key are intentionally not part of this value so
 * request logging or accidental serialization cannot leak credentials.
 */
public record LlmRequest(
    String model,
    List<LlmMessage> messages,
    List<LlmToolDefinition> tools,
    double temperature,
    int maxTokens,
    int timeoutSeconds) {
  public LlmRequest {
    if (model == null || model.isBlank()) {
      throw new IllegalArgumentException("model is required");
    }
    if (messages == null || messages.isEmpty()) {
      throw new IllegalArgumentException("messages are required");
    }
    if (tools == null) {
      throw new IllegalArgumentException("tools must not be null");
    }
    if (temperature < 0 || temperature > 2) {
      throw new IllegalArgumentException("temperature must be between 0 and 2");
    }
    if (maxTokens < 1 || maxTokens > 32768) {
      throw new IllegalArgumentException("maxTokens must be between 1 and 32768");
    }
    if (timeoutSeconds < 1 || timeoutSeconds > 600) {
      throw new IllegalArgumentException("timeoutSeconds must be between 1 and 600");
    }
    messages = List.copyOf(messages);
    tools = List.copyOf(tools);
  }
}
