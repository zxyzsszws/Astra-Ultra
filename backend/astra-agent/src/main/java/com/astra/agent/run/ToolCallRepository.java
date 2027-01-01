package com.astra.agent.run;

import java.util.List;
import java.util.Optional;

public interface ToolCallRepository {
  ToolCall insert(ToolCall call);

  Optional<ToolCall> findById(long id);

  List<ToolCall> findByRunId(long runId);

  /** Conditional state transition; returns true only when stored status == expected. */
  boolean updateIfStatus(ToolCall updated, ToolCallStatus expected);

  void deleteByRunId(long runId);
}
