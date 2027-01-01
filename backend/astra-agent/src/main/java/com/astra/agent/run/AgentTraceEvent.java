package com.astra.agent.run;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Persisted, user-visible run event. Payload must never contain private reasoning or secrets. */
public record AgentTraceEvent(
    long runId,
    int seq,
    AgentTraceType type,
    Map<String, Object> payload,
    OffsetDateTime createdAt) {
  public AgentTraceEvent {
    if (type == null) {
      throw new IllegalArgumentException("type is required");
    }
    if (seq < 1) {
      throw new IllegalArgumentException("seq must be positive");
    }
    payload = payload == null ? Map.of()
        : Collections.unmodifiableMap(new LinkedHashMap<>(payload));
    if (createdAt == null) {
      throw new IllegalArgumentException("createdAt is required");
    }
  }
}
