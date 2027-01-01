package com.astra.agent.run;

import com.astra.agent.tool.ToolName;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** One persisted tool invocation. Arguments are exactly the validated proposal snapshot. */
public record ToolCall(
    long id,
    long runId,
    ToolName toolName,
    Map<String, Object> arguments,
    ToolCallStatus status,
    boolean readOnly,
    String resultSummary,
    Map<String, Object> resultData,
    String errorMessage,
    OffsetDateTime createdAt,
    OffsetDateTime startedAt,
    OffsetDateTime endedAt) {
  public ToolCall {
    if (toolName == null || status == null) {
      throw new IllegalArgumentException("toolName and status are required");
    }
    arguments = arguments == null ? Map.of()
        : Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
    resultSummary = resultSummary == null ? "" : resultSummary;
    resultData = resultData == null ? null
        : Collections.unmodifiableMap(new LinkedHashMap<>(resultData));
  }

  public ToolCall withStatus(ToolCallStatus newStatus, OffsetDateTime now, String summary,
                             Map<String, Object> data, String error) {
    OffsetDateTime started = startedAt;
    if (started == null && (newStatus == ToolCallStatus.EXECUTING
        || newStatus == ToolCallStatus.SUCCEEDED || newStatus == ToolCallStatus.FAILED)) {
      started = now;
    }
    OffsetDateTime ended = newStatus == ToolCallStatus.SUCCEEDED
        || newStatus == ToolCallStatus.FAILED || newStatus == ToolCallStatus.REJECTED
        || newStatus == ToolCallStatus.CANCELLED ? now : endedAt;
    return new ToolCall(id, runId, toolName, arguments, newStatus, readOnly,
        summary == null ? resultSummary : summary,
        data == null ? resultData : data, error, createdAt, started, ended);
  }
}
