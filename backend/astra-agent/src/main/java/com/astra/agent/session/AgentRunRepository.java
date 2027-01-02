package com.astra.agent.session;

import java.util.List;
import java.util.Optional;

public interface AgentRunRepository {
  AgentRun insert(AgentRun run);

  /** Conditional update: succeeds only when the stored run still has {@code expectedStatus}. */
  boolean updateIfStatus(AgentRun updated, AgentRunStatus expectedStatus);

  Optional<AgentRun> findById(long id);

  Optional<AgentRun> lock(long id);

  Optional<AgentRun> active(long userId, boolean forUpdate);

  List<AgentRun> activeRuns();

  Optional<AgentRun> findActiveBySessionId(long sessionId);

  List<AgentRun> findBySessionId(long sessionId);

  void deleteById(long id);

  void deleteBySessionId(long sessionId);
}
