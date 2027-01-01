package com.astra.agent.tool;

import com.astra.common.security.CurrentUser;
import java.util.Map;

public interface ToolHandler {
  ToolName name();

  String description();

  Map<String, Object> inputSchema();

  /** Proposal-time domain validation (visibility, active assignee, source messages...). */
  void validate(CurrentUser actor, Map<String, Object> arguments);

  /** Executes with server-reloaded identity; must never trust identity fields from arguments. */
  ToolExecutionResult execute(ToolContext context, Map<String, Object> arguments);

  /** Human-readable argument summary used on trace/approval cards; never include secrets. */
  String summarizeArguments(Map<String, Object> arguments);
}
