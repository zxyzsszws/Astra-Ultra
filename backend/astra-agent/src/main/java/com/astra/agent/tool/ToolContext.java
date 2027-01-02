package com.astra.agent.tool;

import com.astra.common.security.CurrentUser;

/** Server-side execution context. Identity only comes from CurrentUserProvider. */
public record ToolContext(CurrentUser actor, long runId, long toolCallId, Long approvalId,
                          Runnable checkpoint,
                          java.util.function.Consumer<java.util.Map<String, Object>> progress) {
  public ToolContext(CurrentUser actor, long runId, long toolCallId, Long approvalId) {
    this(actor, runId, toolCallId, approvalId, () -> {}, ignored -> {});
  }
  public ToolContext {
    if (actor == null) {
      throw new IllegalArgumentException("actor is required");
    }
  }
}
