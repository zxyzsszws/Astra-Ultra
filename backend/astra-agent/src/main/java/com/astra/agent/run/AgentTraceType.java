package com.astra.agent.run;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Trace event types defined by OpenAPI AgentTraceEvent.oneOf. */
public enum AgentTraceType {
  RUN_STARTED("run_started"),
  STATUS("status"),
  TEXT_DELTA("text_delta"),
  TEXT("text"),
  TOOL_CALL("tool_call"),
  TOOL_RESULT("tool_result"),
  APPROVAL_REQUIRED("approval_required"),
  APPROVAL_DECIDED("approval_decided"),
  ERROR("error"),
  RUN_FINISHED("run_finished");

  private final String wireName;

  AgentTraceType(String wireName) {
    this.wireName = wireName;
  }

  @JsonValue
  public String wireName() {
    return wireName;
  }

  @JsonCreator
  public static AgentTraceType fromWire(String value) {
    return Arrays.stream(values()).filter(t -> t.wireName.equals(value)).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown trace type"));
  }
}
