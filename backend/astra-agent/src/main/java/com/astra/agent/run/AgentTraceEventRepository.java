package com.astra.agent.run;

import java.util.List;

public interface AgentTraceEventRepository {
  AgentTraceEvent insert(AgentTraceEvent event);

  int maxSeq(long runId);

  List<AgentTraceEvent> findByRunId(long runId);

  List<AgentTraceEvent> findByRunIdAfterSeq(long runId, int afterSeq);

  void deleteByRunId(long runId);
}
