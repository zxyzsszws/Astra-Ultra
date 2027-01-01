package com.astra.agent.session;

import java.time.OffsetDateTime;
import java.util.List;

public record AgentSession(
    long id,
    long userId,
    String title,
    List<AgentContextRef> contextRefs,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt) {
  public AgentSession {
    title = title == null ? "" : title;
    contextRefs = contextRefs == null ? List.of() : List.copyOf(contextRefs);
    createdAt = createdAt == null ? OffsetDateTime.now() : createdAt;
    updatedAt = updatedAt == null ? createdAt : updatedAt;
  }
}
