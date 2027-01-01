package com.astra.agent.session;

import java.time.OffsetDateTime;
import java.util.List;

public record AgentRun(
    long id,
    long sessionId,
    long userId,
    Long skillId,
    AgentRunStatus status,
    long inputMessageId,
    Long outputMessageId,
    List<AgentContextRef> contextRefs,
    int stepCount,
    String errorCode,
    String errorMessage,
    OffsetDateTime startedAt,
    OffsetDateTime endedAt,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt) {
  public AgentRun {
    if (status == null) {
      throw new IllegalArgumentException("status is required");
    }
    contextRefs = contextRefs == null ? List.of() : List.copyOf(contextRefs);
    startedAt = startedAt == null ? OffsetDateTime.now() : startedAt;
    createdAt = createdAt == null ? startedAt : createdAt;
    updatedAt = updatedAt == null ? createdAt : updatedAt;
  }

  public AgentRun withStatus(AgentRunStatus newStatus, OffsetDateTime now, String code, String message) {
    OffsetDateTime end = newStatus == null || newStatus.active() ? null : now;
    return new AgentRun(id, sessionId, userId, skillId, newStatus, inputMessageId, outputMessageId,
        contextRefs, stepCount, code, message, startedAt, end, createdAt, now);
  }

  public AgentRun withOutputMessageId(Long messageId, OffsetDateTime now) {
    return new AgentRun(id, sessionId, userId, skillId, status, inputMessageId, messageId,
        contextRefs, stepCount, errorCode, errorMessage, startedAt, endedAt, createdAt, now);
  }

  public AgentRun withStepCount(int value, OffsetDateTime now) {
    return new AgentRun(id, sessionId, userId, skillId, status, inputMessageId, outputMessageId,
        contextRefs, value, errorCode, errorMessage, startedAt, endedAt, createdAt, now);
  }
}
