package com.astra.agent.tool;

import java.util.List;
import java.util.Map;

public record ToolExecutionResult(
    boolean success,
    String summary,
    Map<String, Object> data,
    List<ToolReference> refs,
    String errorMessage) {
  public ToolExecutionResult {
    summary = summary == null ? "" : summary;
    data = data == null ? Map.of() : data;
    refs = refs == null ? List.of() : List.copyOf(refs);
  }

  public static ToolExecutionResult ok(String summary, Map<String, Object> data,
                                       List<ToolReference> refs) {
    return new ToolExecutionResult(true, summary, data, refs, null);
  }

  public static ToolExecutionResult fail(String message) {
    return new ToolExecutionResult(false, message == null ? "工具执行失败" : message,
        Map.of(), List.of(), message == null ? "工具执行失败" : message);
  }
}
