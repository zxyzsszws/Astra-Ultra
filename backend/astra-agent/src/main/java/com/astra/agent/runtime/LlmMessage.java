package com.astra.agent.runtime;

import java.util.List;

/** Chat message sent to the model. Visibility and authorization are decided by the server only. */
public record LlmMessage(Role role, String content, String toolCallId, String toolName,
                         List<LlmToolCall> toolCalls) {
  public enum Role { SYSTEM, USER, ASSISTANT, TOOL }

  public LlmMessage {
    if (role == null) {
      throw new IllegalArgumentException("role is required");
    }
    content = content == null ? "" : content;
    toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
  }

  public static LlmMessage system(String content) {
    return new LlmMessage(Role.SYSTEM, content, null, null, List.of());
  }

  public static LlmMessage user(String content) {
    return new LlmMessage(Role.USER, content, null, null, List.of());
  }

  public static LlmMessage assistant(String content) {
    return new LlmMessage(Role.ASSISTANT, content, null, null, List.of());
  }

  public static LlmMessage assistantToolCalls(List<LlmToolCall> toolCalls) {
    return new LlmMessage(Role.ASSISTANT, "", null, null, toolCalls);
  }

  public static LlmMessage tool(String toolCallId, String toolName, String content) {
    return new LlmMessage(Role.TOOL, content, toolCallId, toolName, List.of());
  }
}
