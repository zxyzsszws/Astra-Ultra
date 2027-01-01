package com.astra.agent.session;

import java.time.OffsetDateTime;
import java.util.List;

public record AgentMessage(
    long id,
    long sessionId,
    MessageRole role,
    String content,
    Long runId,
    List<AgentContextRef> contextRefs,
    OffsetDateTime createdAt) {
  public AgentMessage {
    if (role == null) {
      throw new IllegalArgumentException("role is required");
    }
    content = content == null ? "" : content;
    contextRefs = contextRefs == null ? List.of() : List.copyOf(contextRefs);
    createdAt = createdAt == null ? OffsetDateTime.now() : createdAt;
  }

  public AgentMessage withRunId(Long value) {
    return new AgentMessage(id, sessionId, role, content, value, contextRefs, createdAt);
  }
}
