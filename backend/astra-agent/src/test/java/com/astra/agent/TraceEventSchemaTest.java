package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.astra.agent.run.AgentTraceEvent;
import com.astra.agent.run.AgentTraceType;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Builds one example of each of the ten OpenAPI AgentTraceEvent variants. */
class TraceEventSchemaTest {
  private static final long RUN_ID = 7L;
  private static final OffsetDateTime AT = OffsetDateTime.parse("2026-12-28T10:00:00+08:00");

  private long seq = 1;

  private AgentTraceEvent event(AgentTraceType type, Map<String, Object> payload) {
    return new AgentTraceEvent(RUN_ID, (int) seq++, type, payload, AT);
  }

  private static Map<String, Object> payload(Object... pairs) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i + 1 < pairs.length; i += 2) {
      map.put(String.valueOf(pairs[i]), pairs[i + 1]);
    }
    return map;
  }

  @Test
  void allTenTraceEventShapesMatchOpenApiRequiredFields() {
    AgentTestHarness h = new AgentTestHarness();
    List<AgentTraceEvent> examples = List.of(
        event(AgentTraceType.RUN_STARTED, payload("runId", RUN_ID, "sessionId", 11L)),
        event(AgentTraceType.STATUS, payload("status", "thinking", "message", "正在分析")),
        event(AgentTraceType.TEXT_DELTA, payload("delta", "你好")),
        event(AgentTraceType.TEXT, payload("text", "你好，已完成分析。", "messageId", 99L)),
        event(AgentTraceType.TOOL_CALL, payload(
            "toolCallId", 3L, "toolName", "analyze_event", "readOnly", true,
            "argumentsSummary", "eventId=2")),
        event(AgentTraceType.TOOL_RESULT, payload(
            "toolCallId", 3L, "toolName", "create_task", "status", "SUCCEEDED",
            "resultSummary", "已创建任务 T-201",
            "refs", List.of(
                Map.of("type", "TASK", "id", 201L, "code", "T-201", "eventId", 2L),
                Map.of("type", "QUESTION", "id", 20L, "code", "Q-101")))),
        event(AgentTraceType.APPROVAL_REQUIRED, payload(
            "approvalId", 4L, "toolCallId", 3L, "toolName", "create_task",
            "summary", "eventId=2，任务=测试", "expiresAt", "2026-12-28T10:10:00+08:00")),
        event(AgentTraceType.APPROVAL_DECIDED, payload(
            "approvalId", 4L, "decision", "REJECTED", "toolStatus", "REJECTED")),
        event(AgentTraceType.ERROR, payload(
            "code", "LLM_UPSTREAM_ERROR", "message", "模型服务暂时不可用", "retryable", true)),
        event(AgentTraceType.RUN_FINISHED, payload(
            "status", "SUCCEEDED", "messageId", 99L)));

    assertThat(examples).extracting(AgentTraceEvent::type)
        .containsExactly(AgentTraceType.values());
    for (AgentTraceEvent example : examples) {
      TraceSchemaAssert.assertValid(example, h.json);
    }
    // Optional errorCode variant of run_finished is also schema-valid.
    AgentTraceEvent failed = new AgentTraceEvent(RUN_ID, 11, AgentTraceType.RUN_FINISHED,
        payload("status", "FAILED", "errorCode", "INTERNAL_ERROR"), AT);
    TraceSchemaAssert.assertValid(failed, h.json);
  }
}
