package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.session.AgentContextRef;
import com.astra.agent.session.AgentContextRefType;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.support.AgentJson;
import com.astra.agent.tool.ToolContext;
import com.astra.agent.tool.ToolName;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ConversationSummaryTest {
  private final AgentTestHarness h = new AgentTestHarness();

  private void seed() {
    h.clock.advance(Duration.ofDays(3));
    h.core.conversationMembers.put(5L, Set.of(AgentTestHarness.USER_MAIN));
    h.core.messages.remove(900L);
    var start = OffsetDateTime.parse("2026-11-01T10:00:00+08:00");
    for (int i = 0; i < 1500; i++) {
      h.core.putMessage(9201 + i * 3, 5, AgentTestHarness.USER_MAIN,
          "进展" + i + "完成验收\"\\\n😀".repeat(80), start.plusDays(i / 50));
    }
  }

  @Test
  void stubSummarizesOnlyDisplayedContentAndKeepsRealReadIds() {
    seed();
    h.llm.onRequest = request -> {
      if (h.llm.callCount() == 1) {
        assertThat(request.messages().get(0).content()).contains("conversationId=5");
        h.llm.enqueueToolCall("summary", "summarize_conversation",
            "{\"conversationId\":5,\"timeRange\":365,\"limit\":100}");
        return;
      }
      String content = request.messages().get(request.messages().size() - 1).content();
      assertThat(content.length()).isLessThanOrEqualTo(4000);
      JsonNode result = AgentJson.read(h.json, content, JsonNode.class);
      var data = result.path("data");
      assertThat(data.path("coverage").asText()).isEqualTo("PARTIAL");
      assertThat(data.path("readCount").asInt()).isEqualTo(100);
      assertThat(data.path("timeRange").asInt()).isEqualTo(365);
      assertThat(data.path("readMessageIds").size()).isEqualTo(100);
      for (int i = 0; i < 100; i++) {
        assertThat(data.path("readMessageIds").get(i).asLong()).isEqualTo(9201 + (1400 + i) * 3);
      }
      var shown = data.path("messages");
      assertThat(shown.size()).isBetween(1, 99).isEqualTo(data.path("shownCount").asInt());
      assertThat(result.path("refs").size()).isEqualTo(shown.size() + 1);
      for (int i = 0; i < shown.size(); i++) {
        var item = shown.get(i);
        var source = h.core.messages.get(item.path("id").asLong());
        assertThat(source.conversationId()).isEqualTo(5);
        assertThat(source.content()).startsWith(item.path("content").asText());
        assertThat(result.path("refs").get(i + 1).path("id").asLong()).isEqualTo(source.id());
      }
      var latest = shown.get(shown.size() - 1);
      assertThat(latest.path("content").asText()).startsWith("进展1499");
      h.llm.enqueueText("仅覆盖部分消息（" + shown.size() + " 条摘录），"
          + latest.path("content").asText().substring(0, 10));
    };
    long id = h.startRun(h.newSession().id(), "总结近365天",
        List.of(new AgentContextRef(AgentContextRefType.CONVERSATION, 5)), null).runId();
    assertThat(h.run(id).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.run(id).stepCount()).isEqualTo(2);
    var call = h.toolCalls.findByRunId(id).get(0);
    var refs = h.json.valueToTree(call.resultData()).path("refs");
    assertThat(refs.size()).isEqualTo(101);
    for (int i = 1; i <= 100; i++) {
      var row = h.core.messages.get(refs.get(i).path("id").asLong());
      assertThat(row.conversationId()).isEqualTo(5);
      assertThat(refs.get(i).path("code").asText()).isEqualTo(row.code());
    }
  }

  @Test
  void emptyWindowsDoNotFallBackToOlderMessagesOrExplicitOutOfWindowIds() {
    seed();
    for (int days : List.of(7, 30)) {
      h.llm.enqueueToolCall("empty", "summarize_conversation",
          "{\"conversationId\":5,\"timeRange\":" + days + "}");
      h.llm.enqueueText("所选时段没有可见消息");
      long id = h.startRun(h.newSession().id(), "总结近" + days + "天").runId();
      var request = h.llm.requests.get(h.llm.callCount() - 1);
      var data = AgentJson.read(h.json, request.messages().get(request.messages().size() - 1)
          .content(), JsonNode.class).path("data");
      assertThat(data.path("coverage").asText()).isEqualTo("EMPTY");
      assertThat(data.path("timeRange").asInt()).isEqualTo(days);
      assertThat(data.path("messages").size()).isZero();
      assertThat(h.toolCalls.findByRunId(id).get(0).resultSummary()).contains("无可见消息");
      assertThat(execute(Map.of("conversationId", 5, "messageIds", List.of(9201),
          "timeRange", days))).containsEntry("coverage", "EMPTY");
    }
  }

  private Map<String, Object> execute(Map<String, Object> args) {
    return h.registry.handler(ToolName.SUMMARIZE_CONVERSATION)
        .execute(new ToolContext(h.core.requireCurrent(), 1, 2, null), args).data();
  }

  @Test
  void pageLimitsContentLimitsAndWindowEdgesAreConservative() {
    assertThat(execute(Map.of("conversationId", 4, "limit", 3))).containsEntry("coverage", "COMPLETE");
    for (int n : List.of(1, 2)) {
      assertThat(execute(Map.of("conversationId", 4, "limit", n)))
          .containsEntry("coverage", "PARTIAL").containsEntry("readCount", n);
    }
    var now = OffsetDateTime.now(h.clock);
    h.core.putMessage(810, 4, 8, "a".repeat(500), now.minusDays(7));
    h.core.putMessage(811, 4, 8, "未来", now.plusSeconds(1));
    var args = Map.<String, Object>of("conversationId", 4, "timeRange", 7);
    assertThat(execute(args)).containsEntry("coverage", "COMPLETE")
        .containsEntry("readMessageIds", List.of(803L, 804L, 810L));
    h.core.putMessage(810, 4, 8, "a".repeat(499) + "😀", now.minusDays(7));
    assertThat(execute(args)).containsEntry("coverage", "PARTIAL");
    assertThat(execute(Map.of("conversationId", 4, "messageIds", List.of(803, 804), "limit", 1)))
        .containsEntry("coverage", "PARTIAL").containsEntry("readMessageIds", List.of(804L));
  }

  @Test
  void escapedContentAndLargeInternalIdsStillFitTheSerializedBudget() {
    h.core.messages.clear();
    for (int i = 0; i < 100; i++) {
      h.core.putMessage(Long.MAX_VALUE - i, 4, 8, "\u0001".repeat(500), OffsetDateTime.now(h.clock));
    }
    h.llm.enqueueToolCall("budget", "summarize_conversation", "{\"conversationId\":4,\"limit\":100}");
    h.llm.enqueueText("部分摘录");
    h.startRun(h.newSession().id(), "总结");
    var request = h.llm.requests.get(1);
    String content = request.messages().get(request.messages().size() - 1).content();
    assertThat(content.length()).isLessThanOrEqualTo(4000);
    var result = AgentJson.read(h.json, content, JsonNode.class);
    assertThat(result.at("/data/readMessageIds").size()).isEqualTo(100);
    assertThat(result.at("/data/messages/0/id").asLong()).isEqualTo(Long.MAX_VALUE);
    assertThat(result.at("/data/messages/0/contentTruncated").asBoolean()).isTrue();
    assertThat(result.at("/data/messages/0/content").asText()).isNotEmpty();
  }

  @Test
  void mixedIdsFailAsOneBatchWithoutDisclosingMembershipOrExistence() {
    for (int bad : List.of(999, 900, 900)) {
      h.llm.enqueueToolCall("bad", "summarize_conversation",
          "{\"conversationId\":4,\"messageIds\":[803," + bad + "]}");
      h.llm.enqueueText("无法读取");
      var id = h.startRun(h.newSession().id(), "解读").runId();
      var call = h.toolCalls.findByRunId(id).get(0);
      assertThat(call.status()).isEqualTo(ToolCallStatus.FAILED);
      assertThat(call.errorMessage()).isEqualTo("部分消息不存在或不可访问");
      assertThat(call.resultData()).isNull();
      if (bad == 900) {
        h.core.conversationMembers.put(5L, Set.of(AgentTestHarness.USER_MAIN));
      }
    }
  }
}
