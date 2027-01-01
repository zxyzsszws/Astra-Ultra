package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.astra.agent.runtime.LlmMessage;
import com.astra.agent.runtime.LlmRequest;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.support.AgentJson;
import com.astra.workbench.api.WorkbenchQueryService.Event;
import com.astra.workbench.api.WorkbenchQueryService.Question;
import com.astra.workbench.api.WorkbenchQueryService.Task;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;

class ToolTranscriptRuntimeTest {
  private final AgentTestHarness h = new AgentTestHarness();

  @Test
  void longEventPreservesFactsAndCompleteRowsWithMatchingReferences() {
    List<Question> questions = IntStream.range(0, 12).mapToObj(i ->
        new Question(100 + i, "Q-" + i, "核对问题 " + i, "查明\"原因".repeat(52), 38L,
            8L, "OPEN", List.of(803L))).toList();
    List<Task> tasks = IntStream.range(0, 8).mapToObj(i ->
        new Task(100 + i, "T-" + i, "准备物资 " + i + "。".repeat(100), 8L, "OPEN",
            "下周", List.of(804L))).toList();
    h.workbench.events.put(38L, new Event(38, "XM-1143", "维修", "已排查", "准备备件",
        questions, tasks, List.of(803L, 804L)));

    runTool("analyze_event", "{\"eventId\":38}", (result, stored) -> {
      assertThat(result.path("coverage").asText()).isEqualTo("PARTIAL");
      JsonNode event = result.at("/data/event");
      assertThat(event.path("id").asLong()).isEqualTo(38L);
      assertThat(event.path("code").asText()).isEqualTo("XM-1143");
      assertThat(event.path("progressSummary").asText()).isEqualTo("已排查");
      assertThat(event.path("nextStep").asText()).isEqualTo("准备备件");
      assertThat(event.path("evidenceMessageIds")).containsExactlyElementsOf(
          stored.at("/data/event/evidenceMessageIds"));
      JsonNode shownQuestions = event.path("questions");
      JsonNode shownTasks = event.path("tasks");
      assertThat(shownQuestions.size()).isBetween(1, questions.size() - 1);
      assertThat(shownTasks).isNotEmpty();
      assertThat(shownQuestions).allMatch(node -> contains(stored.at("/data/event/questions"), node));
      assertThat(shownTasks).allMatch(node -> contains(stored.at("/data/event/tasks"), node));
      assertReferences(result, stored);
      assertThat(result.path("refs")).hasSize(1 + shownQuestions.size() + shownTasks.size());
      assertReferenceFor(result, "EVENT", event, null);
      shownQuestions.forEach(q -> assertReferenceFor(result, "QUESTION", q, null));
      shownTasks.forEach(task -> assertReferenceFor(result, "TASK", task, 38L));
    });
  }

  @Test
  void longDraftRetainsActualTextWithExplicitTruncationAndVisibleCitations() {
    h.workbench.events.put(38L, new Event(38, "XM-1143", "维修",
        "现场已排查\n" + "\"\\\t😀".repeat(1200), "准备备件", List.of(), List.of(),
        List.of(803L, 804L, 900L)));

    runTool("draft_reply", "{\"eventId\":38,\"purpose\":\"通报维修\"}", (result, stored) -> {
      assertThat(result.path("coverage").asText()).isEqualTo("PARTIAL");
      assertThat(result.at("/data/draftTruncated").asBoolean()).isTrue();
      String excerpt = result.at("/data/draft").asText();
      String original = stored.at("/data/draft").asText();
      assertThat(excerpt).startsWith("关于「通报维修」：事件 XM-1143（维修）当前进展：现场已排查");
      assertThat(original).startsWith(excerpt);
      assertThat(excerpt.length()).isLessThan(original.length());
      assertThat(Character.isHighSurrogate(excerpt.charAt(excerpt.length() - 1))).isFalse();
      assertDraftReferences(result, stored);
      assertThat(result.toString()).doesNotContain("其他组内部消息", "M-900");
    });
    assertThat(h.core.sendCount).isZero();
  }

  @Test
  void draftStaysCompleteWhenOnlyDuplicatedContextExceedsTheBudget() {
    h.workbench.events.put(38L, new Event(38, "XM-1143", "维修", "现场已排查。".repeat(430),
        "准备备件", List.of(), List.of(), List.of(803L, 804L)));

    runTool("draft_reply", "{\"eventId\":38}", (result, stored) -> {
      assertThat(result.path("coverage").asText()).isEqualTo("PARTIAL");
      assertThat(result.at("/data/draftTruncated").asBoolean()).isFalse();
      assertThat(result.at("/data/draft")).isEqualTo(stored.at("/data/draft"));
      assertDraftReferences(result, stored);
    });
  }

  private void assertDraftReferences(JsonNode result, JsonNode stored) {
    assertThat(result.at("/data/sent").isBoolean()).isTrue();
    assertThat(result.at("/data/sent").asBoolean()).isFalse();
    assertReferences(result, stored);
    JsonNode citations = result.at("/data/citations");
    assertThat(citations).isNotEmpty().allMatch(node -> contains(stored.at("/data/citations"), node));
    assertThat(result.path("refs")).hasSize(1 + citations.size());
    assertReferenceFor(result, "EVENT", result.at("/data/event"), null);
    citations.forEach(citation -> assertReferenceFor(result, "MESSAGE", citation, null));
  }

  private void assertReferences(JsonNode result, JsonNode stored) {
    assertThat(result.path("refs")).isNotEmpty().allMatch(node -> contains(stored.path("refs"), node));
  }

  private static boolean contains(JsonNode array, JsonNode node) {
    return StreamSupport.stream(array.spliterator(), false).anyMatch(node::equals);
  }

  private void assertReferenceFor(JsonNode result, String type, JsonNode row, Long eventId) {
    assertThat(result.path("refs")).anySatisfy(ref -> {
      assertThat(ref.path("type").asText()).isEqualTo(type);
      assertThat(ref.path("id").asLong()).isEqualTo(row.path("id").asLong());
      assertThat(ref.path("code").asText()).isEqualTo(row.path("code").asText());
      if (eventId != null) {
        assertThat(ref.path("eventId").asLong()).isEqualTo(eventId);
      }
    });
  }

  private void runTool(String tool, String arguments,
                       BiConsumer<JsonNode, JsonNode> check) {
    long sessionId = h.newSession().id();
    h.llm.enqueueToolCall("tool", tool, arguments);
    h.llm.onRequest = (LlmRequest request) -> {
      if (h.llm.callCount() != 2) {
        return;
      }
      LlmMessage message = request.messages().get(request.messages().size() - 1);
      assertThat(message.role()).isEqualTo(LlmMessage.Role.TOOL);
      assertThat(message.toolName()).isEqualTo(tool);
      assertThat(message.content()).hasSizeLessThanOrEqualTo(4000);
      JsonNode result = AgentJson.read(h.json, message.content(), JsonNode.class);
      assertThat(result.path("status").asText()).isEqualTo("SUCCEEDED");
      long runId = h.runs.findBySessionId(sessionId).get(0).id();
      String storedJson = AgentJson.write(h.json, h.toolCalls.findByRunId(runId).get(0).resultData());
      assertThat(storedJson.length()).isGreaterThan(4000);
      JsonNode stored = AgentJson.read(h.json, storedJson, JsonNode.class);
      check.accept(result, stored);
      h.llm.enqueueText("已结合工具结果回答");
    };
    long id = h.startRun(sessionId, "请处理事件", List.of(
        new com.astra.agent.session.AgentContextRef(com.astra.agent.session.AgentContextRefType.EVENT, 38)),
        null).runId();
    assertThat(h.run(id).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.llm.callCount()).isEqualTo(2);
  }
}
