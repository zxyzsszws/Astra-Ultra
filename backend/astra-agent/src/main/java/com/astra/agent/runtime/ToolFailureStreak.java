package com.astra.agent.runtime;

import com.astra.agent.run.ToolCall;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.tool.SummarizeConversationTool;
import com.astra.agent.tool.ToolName;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Local to a continuous runtime slice. A successful read (even empty) or approval resets it. */
final class ToolFailureStreak {
  private static final int LIMIT = 3;
  private Failure previous;
  private int count;

  boolean observe(ToolCall call) {
    if (call.status() != ToolCallStatus.FAILED) {
      previous = null;
      count = 0;
      return false;
    }
    Map<String, Object> args = new HashMap<>();
    call.arguments().forEach((key, value) -> {
      if (value != null) {
        args.put(key, normalized(value));
      }
    });
    // Guesses within the same conversation are not progress, even if the batch size changes.
    if (call.toolName() == ToolName.SUMMARIZE_CONVERSATION && args.containsKey("messageIds")
        && SummarizeConversationTool.INACCESSIBLE_MESSAGES.equals(call.errorMessage())) {
      args.keySet().retainAll(Set.of("conversationId"));
    }
    Failure current = new Failure(call.toolName(), call.errorMessage(), args);
    count = current.equals(previous) ? count + 1 : 1;
    previous = current;
    return count >= LIMIT;
  }

  private static Object normalized(Object value) {
    if (value instanceof Number n && Double.isFinite(n.doubleValue())) {
      return new BigDecimal(n.toString()).stripTrailingZeros();
    }
    return value instanceof String text ? text.strip() : value;
  }

  private record Failure(ToolName tool, String reason, Map<String, Object> arguments) {}
}
