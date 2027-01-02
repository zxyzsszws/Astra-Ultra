package com.astra.agent;

import com.astra.agent.run.AgentTraceEvent;
import com.astra.common.error.ErrorCode;
import com.astra.agent.tool.ToolName;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Validates trace event JSON against docs/openapi.yaml payload required/allowed fields. */
public final class TraceSchemaAssert {
  private TraceSchemaAssert() {}

  public static void assertValid(AgentTraceEvent event, ObjectMapper json) {
    assertThat(event.seq()).isGreaterThan(0);
    assertThat(event.createdAt()).isNotNull();
    Map<String, Object> payload = event.payload();
    switch (event.type()) {
      case RUN_STARTED -> {
        exactKeys(payload, Set.of("runId", "sessionId"), Set.of("runId", "sessionId"));
        assertThat(((Number) payload.get("runId")).longValue()).isEqualTo(event.runId());
        assertThat(((Number) payload.get("sessionId")).longValue()).isPositive();
      }
      case STATUS -> {
        exactKeys(payload, Set.of("status"), Set.of("status", "message", "progress"));
        if (payload.containsKey("progress")) {
          JsonNode progress = json.valueToTree(payload.get("progress"));
          assertThat(fieldNames(progress)).contains("phase", "toolCallId", "readCount", "processedCount");
          assertThat(progress.path("phase").asText()).isIn("READ", "MAP", "REDUCE", "FINAL");
          assertThat(progress.path("processedCount").asInt()).isBetween(0, progress.path("readCount").asInt());
        }
        assertThat(payload.get("status")).isInstanceOf(String.class);
      }
      case TEXT_DELTA -> {
        exactKeys(payload, Set.of("delta"), Set.of("delta"));
        assertThat(payload.get("delta")).isInstanceOf(String.class);
      }
      case TEXT -> {
        exactKeys(payload, Set.of("text"), Set.of("text", "messageId"));
        assertThat(payload.get("text")).isInstanceOf(String.class);
      }
      case TOOL_CALL -> {
        exactKeys(payload, Set.of("toolCallId", "toolName", "readOnly", "argumentsSummary"),
            Set.of("toolCallId", "toolName", "readOnly", "argumentsSummary"));
        assertThat(((Number) payload.get("toolCallId")).longValue()).isPositive();
        assertThat(ToolName.find(String.valueOf(payload.get("toolName")))).isPresent();
        assertThat(payload.get("readOnly")).isInstanceOf(Boolean.class);
        assertThat(payload.get("argumentsSummary")).isInstanceOf(String.class);
      }
      case TOOL_RESULT -> {
        exactKeys(payload, Set.of("toolCallId", "toolName", "status", "resultSummary"),
            Set.of("toolCallId", "toolName", "status", "resultSummary", "refs", "coverage"));
        if (payload.containsKey("coverage")) {
          JsonNode coverage = json.valueToTree(payload.get("coverage"));
          assertThat(fieldNames(coverage)).contains("scope", "state", "readCount", "processedCount");
          assertThat(coverage.path("scope").asText()).isIn("DATE_RANGE", "SELECTED", "ALL");
          assertThat(coverage.path("state").asText()).isIn("COMPLETE", "EMPTY", "PARTIAL");
          if (coverage.path("state").asText().equals("PARTIAL")) {
            assertThat(coverage.path("reason").asText()).isNotBlank();
          } else {
            assertThat(coverage.path("totalCount").asInt(-1)).isEqualTo(coverage.path("processedCount").asInt());
          }
        }
        assertThat(((Number) payload.get("toolCallId")).longValue()).isPositive();
        assertThat(ToolName.find(String.valueOf(payload.get("toolName")))).isPresent();
        assertThat(event.payload().get("status")).isIn(
            "PROPOSED", "PENDING_APPROVAL", "APPROVED", "REJECTED", "EXECUTING", "SUCCEEDED",
            "FAILED", "CANCELLED");
        assertThat(payload.get("resultSummary")).isInstanceOf(String.class);
        if (payload.containsKey("refs")) {
          assertRefs(payload.get("refs"));
        }
      }
      case APPROVAL_REQUIRED -> {
        exactKeys(payload, Set.of("approvalId", "toolCallId", "toolName", "summary", "expiresAt"),
            Set.of("approvalId", "toolCallId", "toolName", "summary", "expiresAt"));
        assertThat(((Number) payload.get("approvalId")).longValue()).isPositive();
        assertThat(((Number) payload.get("toolCallId")).longValue()).isPositive();
        assertThat(payload.get("toolName")).isIn("create_question", "create_task");
        assertThat(payload.get("summary")).isInstanceOf(String.class);
        assertThat(OffsetDateTime.parse(String.valueOf(payload.get("expiresAt")))).isNotNull();
      }
      case APPROVAL_DECIDED -> {
        exactKeys(payload, Set.of("approvalId", "decision", "toolStatus"),
            Set.of("approvalId", "decision", "toolStatus"));
        assertThat(((Number) payload.get("approvalId")).longValue()).isPositive();
        assertThat(payload.get("decision")).isIn("APPROVED", "REJECTED");
        assertThat(payload.get("toolStatus")).isIn("PROPOSED", "PENDING_APPROVAL", "APPROVED",
            "REJECTED", "EXECUTING", "SUCCEEDED", "FAILED", "CANCELLED");
      }
      case ERROR -> {
        exactKeys(payload, Set.of("code", "message", "retryable"),
            Set.of("code", "message", "retryable"));
        assertThat(ErrorCode.values()).extracting(Enum::name)
            .contains(String.valueOf(payload.get("code")));
        assertThat(payload.get("message")).isInstanceOf(String.class);
        assertThat(payload.get("retryable")).isInstanceOf(Boolean.class);
      }
      case RUN_FINISHED -> {
        exactKeys(payload, Set.of("status"), Set.of("status", "messageId", "errorCode", "answerItems"));
        if (payload.containsKey("answerItems")) {
          assertThat(payload.get("status")).isEqualTo("SUCCEEDED");
          JsonNode items = json.valueToTree(payload.get("answerItems"));
          assertThat(items.isArray()).isTrue();
          Set<Long> seen = new LinkedHashSet<>();
          for (var item : items) {
            assertThat(fieldNames(item)).containsExactlyInAnyOrder("event", "sources");
            var eventRef = item.path("event");
            assertThat(fieldNames(eventRef)).containsExactlyInAnyOrder("type", "id", "code");
            assertThat(eventRef.path("type").asText()).isEqualTo("EVENT");
            assertThat(eventRef.path("id").asLong()).isPositive();
            assertThat(eventRef.path("code").asText()).isNotBlank();
            assertThat(seen.add(eventRef.path("id").asLong())).isTrue();
            assertThat(item.path("sources").isArray()).isTrue();
            assertThat(item.path("sources").size()).isPositive();
            Set<String> sources = new LinkedHashSet<>();
            for (var source : item.path("sources")) {
              assertThat(fieldNames(source)).containsExactlyInAnyOrder("ref", "label");
              var ref = source.path("ref");
              assertRefs(List.of(json.convertValue(ref, Map.class)));
              assertThat(sources.add(ref.path("type").asText() + ref.path("id").asLong())).isTrue();
              assertThat(source.path("label").asText()).isNotBlank().doesNotContain("<", ">", "\n");
            }
          }
        }
        assertThat(payload.get("status")).isIn("SUCCEEDED", "FAILED", "CANCELLED", "TIMEOUT");
        if (payload.containsKey("errorCode")) {
          assertThat(ErrorCode.values()).extracting(Enum::name)
              .contains(String.valueOf(payload.get("errorCode")));
        }
      }
      default -> throw new AssertionError("Unhandled trace type " + event.type());
    }

    JsonNode node = json.valueToTree(event);
    Set<String> topKeys = fieldNames(node);
    assertThat(topKeys).containsExactlyInAnyOrder(
        "runId", "seq", "createdAt", "type", "payload");
    assertThat(node.get("runId").asLong()).isEqualTo(event.runId());
    assertThat(node.get("seq").asInt()).isEqualTo(event.seq());
    assertThat(node.get("type").asText()).isEqualTo(event.type().wireName());
    assertThat(OffsetDateTime.parse(node.get("createdAt").asText())).isNotNull();
    assertThat(node.get("payload").isObject()).isTrue();
  }

  private static void assertRefs(Object refsValue) {
    assertThat(refsValue).isInstanceOf(List.class);
    List<?> refs = (List<?>) refsValue;
    for (Object item : refs) {
      assertThat(item).isInstanceOf(Map.class);
      @SuppressWarnings("unchecked")
      Map<String, Object> ref = (Map<String, Object>) item;
      Set<String> allowed = Set.of("eventId", "type", "id", "code");
      assertThat(allowed).containsAll(ref.keySet());
      assertThat(ref).containsKeys("type", "id", "code");
      assertThat(((Number) ref.get("id")).longValue()).isPositive();
      assertThat(ref.get("type")).isIn("EVENT", "QUESTION", "TASK", "CONVERSATION", "MESSAGE");
      if ("TASK".equals(ref.get("type"))) {
        assertThat(ref).containsKey("eventId");
      }
      if (ref.containsKey("eventId")) {
        assertThat(ref.get("type")).isIn("TASK", "QUESTION");
      }
    }
  }

  private static void exactKeys(Map<String, Object> payload, Set<String> required,
                                Set<String> allowed) {
    assertThat(payload.keySet()).containsAll(required);
    assertThat(allowed).containsAll(payload.keySet());
  }

  private static Set<String> fieldNames(JsonNode node) {
    Set<String> names = new LinkedHashSet<>();
    node.fieldNames().forEachRemaining(names::add);
    return names;
  }
}
