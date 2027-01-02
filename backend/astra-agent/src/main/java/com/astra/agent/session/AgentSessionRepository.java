package com.astra.agent.session;

import java.util.List;
import java.util.Optional;

public interface AgentSessionRepository {
  void lockUserSessions(long userId);

  AgentSession insert(AgentSession session);

  void update(AgentSession session);

  Optional<AgentSession> findById(long id);

  List<AgentSession> findByUserId(long userId, int offset, int limit);

  long countByUserId(long userId);

  void deleteById(long id);
}
