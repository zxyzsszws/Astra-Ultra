package com.astra.agent.session;

import java.util.List;
import java.util.Optional;

public interface AgentMessageRepository {
  AgentMessage insert(AgentMessage message);

  Optional<AgentMessage> findById(long id);

  /** Returns up to {@code limit} newest messages with id smaller than beforeId (when present). */
  List<AgentMessage> findRecent(long sessionId, Long beforeMessageId, int limit);

  /** Returns all messages in ascending id order. */
  List<AgentMessage> findBySessionId(long sessionId);

  void deleteById(long id);

  void deleteBySessionId(long sessionId);
}
