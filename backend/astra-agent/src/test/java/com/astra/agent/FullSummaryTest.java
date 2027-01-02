package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.astra.agent.session.AgentContextRef;
import com.astra.agent.session.AgentContextRefType;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.support.AgentJson;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FullSummaryTest {
  @Test
  void everySourceAndEverySuccessfulBatchParticipatesExactlyOnce() {
    var h = new AgentTestHarness();
    h.properties.setSummaryContextTokens(4096);
    h.core.messages.clear();
    var expected = new LinkedHashMap<Long, String>();
    var start = OffsetDateTime.parse("2026-11-01T00:00:00+08:00");
    for (int i = 0; i < 1500; i++) {
      long id = 9201L + 3 * i;
      String text = "进度" + i + "😀\"\\\n验收".repeat(i % 149 == 0 ? 210 : 25);
      expected.put(id, text);
      h.core.putMessage(id, 4, 8, text, start.plusDays(i / 50));
    }
    h.core.putMessage(99900, 5, 8, "其他会话", start);
    h.core.putMessage(99901, 4, 8, "排他上界", start.plusMonths(1));
    var actual = new LinkedHashMap<Long, String>();
    var paths = new LinkedHashMap<String, List<String>>();
    var attempts = new ArrayList<String>();
    var parts = new LinkedHashMap<Long, Integer>();
    h.llm.onRequest = request -> {
      if (!request.tools().isEmpty()) {
        if (h.llm.callCount() == 1) {
          h.llm.enqueueToolCall("s", "summarize_conversation", """
              {"conversationId":4,"range":"DATE_RANGE","fromDate":"2026-11-01","toDate":"2026-11-30"}
              """);
        } else {
          var tool = request.messages().get(request.messages().size() - 1);
          assertThat(tool.content()).contains("COMPLETE", "1500").doesNotContain("其他会话");
          h.llm.enqueueText("全量总结");
        }
        return;
      }
      var payload = AgentJson.read(h.json, request.messages().get(1).content(), JsonNode.class);
      String batch = payload.path("batch").asText();
      attempts.add(batch);
      if (attempts.size() == 1) {
        h.llm.enqueueFailure("LLM_UPSTREAM_ERROR", "瞬时", true);
        return;
      }
      assertThat(paths).doesNotContainKey(batch);
      var children = new ArrayList<String>();
      long citation = 0;
      for (var row : payload.path("items")) {
        if (payload.path("phase").asText().equals("MAP")) {
          long id = row.path("id").asLong();
          assertThat(row.path("part").asInt()).isEqualTo(parts.merge(id, 1, Integer::sum));
          actual.merge(id, row.path("content").asText(), String::concat);
          citation = id;
        } else {
          children.add(row.path("batch").asText());
          assertThat(row.path("summary").asText()).isEqualTo("汇总" + row.path("batch").asText());
          citation = row.path("sourceIds").get(0).asLong();
        }
      }
      paths.put(batch, children);
      h.llm.enqueueText(AgentJson.write(h.json, Map.of("summary", "汇总" + batch, "sourceIds", List.of(citation))));
    };
    long id = h.startRun(h.newSession().id(), "总结十一月",
        List.of(new AgentContextRef(AgentContextRefType.CONVERSATION, 4)), null).runId();
    assertThat(h.run(id).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.run(id).stepCount()).isEqualTo(2);
    assertThat(h.core.pages).isEqualTo(15);
    assertThat(actual).containsExactlyEntriesOf(expected);
    assertThat(parts.values()).anyMatch(n -> n > 1);
    assertThat(attempts.get(0)).isEqualTo(attempts.get(1));
    assertThat(attempts.size()).isEqualTo(paths.size() + 1);
    var root = attempts.get(attempts.size() - 1);
    var merged = paths.values().stream().flatMap(List::stream).toList();
    assertThat(merged).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(
        paths.keySet().stream().filter(k -> !k.equals(root)).toList());
    assertThat(paths.get(root)).anyMatch(child -> !paths.get(child).isEmpty());
    h.events(id).forEach(e -> TraceSchemaAssert.assertValid(e, h.json));
    var replay = h.traces.replay(id, 2);
    assertThat(replay.toString()).contains("READ", "MAP", "REDUCE", "FINAL", "processedCount=1500",
        "state=COMPLETE").doesNotContain("进度0", "其他会话");
    System.out.printf("Coverage: %d unique, 9201..13698; parts=%d; MAP=%d REDUCE=%d retries=1 edges=%d%n",
        actual.size(), parts.values().stream().mapToInt(Integer::intValue).sum(),
        paths.values().stream().filter(List::isEmpty).count(),
        paths.values().stream().filter(l -> !l.isEmpty()).count(), merged.size());
  }
}
