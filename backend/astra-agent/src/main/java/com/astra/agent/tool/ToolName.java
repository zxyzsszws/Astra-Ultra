package com.astra.agent.tool;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;
import java.util.Optional;

/** The six P0 tools registered in the Agent runtime. */
public enum ToolName {
  ANALYZE_EVENT("analyze_event", true),
  SUMMARIZE_CONVERSATION("summarize_conversation", true),
  DRAFT_REPLY("draft_reply", true),
  CREATE_QUESTION("create_question", false),
  CREATE_TASK("create_task", false),
  QUERY_WORKBENCH("query_workbench", true);

  private final String wireName;
  private final boolean readOnly;

  ToolName(String wireName, boolean readOnly) {
    this.wireName = wireName;
    this.readOnly = readOnly;
  }

  @JsonValue
  public String wireName() {
    return wireName;
  }

  public boolean readOnly() {
    return readOnly;
  }

  @JsonCreator
  public static ToolName fromWire(String value) {
    return find(value).orElseThrow(() -> new IllegalArgumentException("Unknown tool name"));
  }

  public static Optional<ToolName> find(String value) {
    if (value == null) {
      return Optional.empty();
    }
    return Arrays.stream(values()).filter(t -> t.wireName.equals(value)).findFirst();
  }
}
