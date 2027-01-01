package com.astra.agent.approval;

import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.tool.ToolName;
import com.astra.agent.tool.ToolReference;
import java.util.List;

/** Result of one approved-tool execution attempt. Client-safe only. */
public record ToolExecutionOutcome(
    long toolCallId,
    long runId,
    ToolName toolName,
    ToolCallStatus toolStatus,
    boolean executedNow,
    String resultSummary,
    String message,
    List<ToolReference> refs) {
  public ToolExecutionOutcome {
    resultSummary = resultSummary == null ? "" : resultSummary;
    refs = refs == null ? List.of() : List.copyOf(refs);
  }
}
