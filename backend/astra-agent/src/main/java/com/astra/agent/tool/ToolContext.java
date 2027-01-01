package com.astra.agent.tool;

import com.astra.common.security.CurrentUser;

/** Server-side execution context. Identity only comes from CurrentUserProvider. */
public record ToolContext(CurrentUser actor, long runId, long toolCallId, Long approvalId) {
  public ToolContext {
    if (actor == null) {
      throw new IllegalArgumentException("actor is required");
    }
  }
}
