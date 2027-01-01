package com.astra.agent.session;

public record AgentContextRef(AgentContextRefType type, long id) {
  public AgentContextRef {
    if (type == null) {
      throw new IllegalArgumentException("context ref type is required");
    }
    if (id <= 0) {
      throw new IllegalArgumentException("context ref id must be positive");
    }
  }
}
