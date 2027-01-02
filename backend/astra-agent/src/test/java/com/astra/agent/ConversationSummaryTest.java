package com.astra.agent;

import static org.assertj.core.api.Assertions.*;

import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.support.AgentJson;
import com.astra.agent.tool.ToolContext;
import com.astra.agent.tool.ToolName;
import com.astra.agent.tool.ToolValidationException;
import com.astra.common.error.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ConversationSummaryTest {
  private final AgentTestHarness h = new AgentTestHarness();
  private final List<Long> captured = new ArrayList<>();
  private final OffsetDateTime today = OffsetDateTime.parse("2026-12-28T00:00:00+08:00");

  private Map<?, ?> execute(Map<String, Object> args) {
    captured.clear();
    h.llm.onRequest = req -> {
      assertThat(req.tools()).isEmpty();
      JsonNode input = AgentJson.read(h.json, req.messages().get(1).content(), JsonNode.class);
      long id = 0;
      for (var row : input.path("items")) {
        if (row.has("id")) {
          id = row.get("id").asLong();
          captured.add(id);
        } else id = row.path("sourceIds").get(0).asLong();
      }
      h.llm.enqueueText("{\"summary\":\"进展\",\"sourceIds\":[" + id + "]}");
    };
    var result = h.registry.handler(ToolName.SUMMARIZE_CONVERSATION)
        .execute(new ToolContext(h.core.requireCurrent(), 1, 2, null), args);
    assertThat(result.success()).isTrue();
    return (Map<?, ?>) result.data().get("coverage");
  }

  @Test
  void beijingCalendarAndSelectionAreIndependent() {
    assertThat(execute(Map.of("conversationId", 4)).get("state")).isEqualTo("EMPTY");
    assertThat(captured).isEmpty();
    h.core.putMessage(50, 4, 8, "今天", today);
    h.core.putMessage(51, 4, 8, "明天", today.plusDays(1));
    h.core.putMessage(52, 4, 8, "第7天", today.minusDays(6));
    h.core.putMessage(53, 4, 8, "第30天", today.minusDays(29));
    h.core.putMessage(54, 4, 8, "第31天", today.minusDays(30));
    execute(Map.of("conversationId", 4));
    assertThat(captured).containsExactly(50L);
    execute(Map.of("conversationId", 4, "range", "YESTERDAY"));
    assertThat(captured).containsExactly(803L, 804L);
    execute(Map.of("conversationId", 4, "timeRange", 7));
    assertThat(captured).containsExactly(52L, 803L, 804L, 50L);
    execute(Map.of("conversationId", 4, "range", "LAST_30_DAYS"));
    assertThat(captured).containsExactly(53L, 52L, 803L, 804L, 50L);
    execute(Map.of("conversationId", 4, "messageIds", List.of(804, 803, 803)));
    assertThat(captured).containsExactly(803L, 804L);
    assertThatThrownBy(() -> execute(Map.of("conversationId", 4, "range", "DATE_RANGE",
        "fromDate", "2026-02-29", "toDate", "2026-03-01"))).isInstanceOf(ToolValidationException.class);
    assertThatThrownBy(() -> execute(Map.of("conversationId", 4, "messageIds", List.of(803),
        "timeRange", 7))).isInstanceOf(ToolValidationException.class);
  }

  @Test
  void sparseSameTimestampSnapshotAndEscapedLongIdsAtPageBoundaries() {
    for (int limit : List.of(1, 99, 100)) {
      h.core.messages.clear();
      var expected = new ArrayList<Long>();
      for (int i = 0; i < 201; i++) {
        long id = Long.MAX_VALUE - 600 + i * 3;
        h.core.putMessage(id, 4, 8, "\u0001".repeat(500), today);
        expected.add(id);
      }
      h.core.afterPage = () -> h.core.putMessage(77, 4, 8, "快照外", today);
      var result = execute(Map.of("conversationId", 4, "limit", limit, "range", "ALL"));
      assertThat(result.get("state")).isEqualTo("COMPLETE");
      assertThat(captured).containsExactlyElementsOf(expected);
    }
  }

  @Test
  void mixedIdsFailAsOneBatchWithoutDisclosingMembershipOrExistence() {
    for (int bad : List.of(999, 900, 900)) {
      assertThatThrownBy(() -> execute(Map.of("conversationId", 4, "messageIds", List.of(803, bad))))
          .isInstanceOf(BusinessException.class).hasMessageContaining("部分消息不存在或不可访问");
      if (bad == 900) h.core.conversationMembers.put(5L, Set.of(AgentTestHarness.USER_MAIN));
    }
    assertThat(h.llm.requests).isEmpty();
  }

  @Test
  void failedStablePageCannotFallBackToRecentMessagesOrStartAWrite() {
    h.core.afterPage = () -> {
      if (h.core.pages == 2) throw new IllegalStateException("分页不可用");
    };
    h.llm.enqueueToolCall("read", "summarize_conversation", "{\"conversationId\":4,\"range\":\"ALL\",\"limit\":1}");
    h.llm.enqueueToolCall("never", "create_task", "{}");
    long id = h.startWithEvidence(h.newSession().id(), "汇总并创建任务").runId();
    assertThat(h.run(id).status()).isEqualTo(AgentRunStatus.FAILED);
    assertThat(h.events(id).toString()).contains("state=PARTIAL", "readCount=1", "processedCount=0")
        .doesNotContain("COMPLETE", "分页不可用");
    assertThat(h.llm.callCount()).isOne();
    assertThat(h.toolCalls.findByRunId(id)).hasSize(1);
    assertThat(h.workbench.taskCreates).isEmpty();
  }

  @Test
  void budgetExhaustionAndInvalidReduceCitationFailClosed() {
    for (boolean exhaust : List.of(true, false)) {
      var test = new AgentTestHarness();
      test.properties.setSummaryContextTokens(4096);
      if (exhaust) test.properties.setSummaryMaxCalls(1);
      test.core.putMessage(803, 4, 8, "甲".repeat(600), today);
      test.core.putMessage(804, 4, 8, "乙".repeat(600), today);
      test.llm.enqueueToolCall("summary", "summarize_conversation", "{\"conversationId\":4,\"range\":\"ALL\"}");
      test.llm.enqueueText("{\"summary\":\"甲\",\"sourceIds\":[803]}");
      test.llm.enqueueText("{\"summary\":\"乙\",\"sourceIds\":[804]}");
      test.llm.enqueueText("{\"summary\":\"非法引用\",\"sourceIds\":[900]}");
      test.llm.enqueueToolCall("never", "create_task", "{}");
      long id = test.startWithEvidence(test.newSession().id(), "生成任务").runId();
      assertThat(test.llm.callCount()).isEqualTo(exhaust ? 2 : 4);
      assertThat(test.run(id).status()).isEqualTo(AgentRunStatus.FAILED);
      assertThat(test.events(id).toString()).contains("state=PARTIAL").doesNotContain("非法引用", "COMPLETE");
      assertThat(test.toolCalls.findByRunId(id)).hasSize(1);
    }
  }

  @Test
  void invalidCitationAndExhaustedRetryCannotStartAWrite() {
    for (boolean transientError : List.of(false, true)) {
      h.llm.requests.clear();
      h.llm.enqueueToolCall("summary", "summarize_conversation", "{\"conversationId\":4,\"range\":\"ALL\"}");
      if (transientError) {
        h.llm.enqueueFailure("LLM_UPSTREAM_ERROR", "不可回显", true);
        h.llm.enqueueFailure("LLM_UPSTREAM_ERROR", "不可回显", true);
      } else h.llm.enqueueText("{\"summary\":\"伪造\",\"sourceIds\":[900]}");
      long run = h.startWithEvidence(h.newSession().id(), "总结后创建任务").runId();
      assertThat(h.run(run).status()).isEqualTo(AgentRunStatus.FAILED);
      assertThat(h.llm.requests).hasSize(transientError ? 3 : 2);
      assertThat(h.events(run).toString()).contains("PARTIAL").doesNotContain("COMPLETE", "不可回显", "伪造");
      assertThat(h.toolCalls.findByRunId(run)).singleElement()
          .satisfies(c -> assertThat(c.status()).isEqualTo(ToolCallStatus.FAILED));
      assertThat(h.workbench.taskCreates).isEmpty();
    }
  }

  @Test
  void disconnectDoesNotStopSummaryButExplicitStopInterruptsMapAndDropsLateReply() throws Exception {
    for (boolean stop : List.of(false, true)) {
      var jobs = new ArrayList<Runnable>();
      var test = new AgentTestHarness(jobs::add);
      var entered = new java.util.concurrent.CountDownLatch(1);
      var release = new java.util.concurrent.CountDownLatch(1);
      var interrupted = new java.util.concurrent.CountDownLatch(1);
      test.llm.enqueueToolCall("s", "summarize_conversation", "{\"conversationId\":4,\"range\":\"ALL\"}");
      test.llm.enqueueText("{\"summary\":\"内部回答\",\"sourceIds\":[803]}");
      test.llm.enqueueText("最终回答");
      test.llm.onRequest = request -> {
        if (!request.tools().isEmpty()) return;
        entered.countDown();
        try {
          release.await(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException expected) {
          interrupted.countDown();
          Thread.currentThread().interrupt();
        }
      };
      long id = test.startWithEvidence(test.newSession().id(), "摘要").runId();
      var worker = new Thread(jobs.get(0));
      worker.start();
      try {
        assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        var sse = new com.astra.agent.web.AgentSseService(test.eventBus, test.traces, test.runs, test.json, 50);
        sse.stream(id, 0, new java.io.OutputStream() {
          @Override public void write(int b) throws java.io.IOException { throw new java.io.IOException(); }
        });
        assertThat(test.run(id).status()).isEqualTo(AgentRunStatus.RUNNING);
        int cursor = test.events(id).size();
        if (stop) {
          test.chatService.cancelRun(test.core.requireCurrent(), id, "stop");
          assertThat(interrupted.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        }
        release.countDown();
        worker.join(5000);
        assertThat(worker.isAlive()).isFalse();
        assertThat(test.run(id).status()).isEqualTo(stop ? AgentRunStatus.CANCELLED : AgentRunStatus.SUCCEEDED);
        var output = new java.io.ByteArrayOutputStream();
        sse.stream(id, cursor, output);
        String replay = output.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(replay).contains("run_finished", stop ? "PARTIAL" : "COMPLETE")
            .doesNotContain("run_started", "内部回答");
        if (stop) assertThat(replay).doesNotContain("最终回答", "COMPLETE");
        else assertThat(replay).contains("最终回答");
      } finally {
        release.countDown();
        worker.join(5000);
      }
    }
  }

  @Test
  void longBudgetIncludesEarlierStepsButExcludesTimeAwaitingApproval() {
    for (int after : List.of(9, 11)) {
      var test = new AgentTestHarness();
      test.llm.enqueueToolCall("s", "summarize_conversation", "{\"conversationId\":4,\"range\":\"ALL\"}");
      test.llm.enqueueText("{\"summary\":\"结果\",\"sourceIds\":[803]}");
      test.llm.enqueueToolCall("p", "create_question", "{}");
      test.llm.enqueueText("已拒绝");
      test.llm.onRequest = req -> test.clock.advance(Duration.ofSeconds(switch (test.llm.callCount()) {
        case 1 -> 100;
        case 2 -> 790;
        case 4 -> after;
        default -> 0;
      }));
      long id = test.startWithEvidence(test.newSession().id(), "总结后提案").runId();
      assertThat(test.run(id).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);
      test.clock.advance(Duration.ofMinutes(9));
      long call = test.toolCalls.findByRunId(id).get(1).id();
      var approval = test.approvals.findByToolCallId(call).orElseThrow();
      test.approvalService.reject(test.core.requireCurrent(), approval.id(), "", "reject");
      assertThat(test.run(id).status()).isEqualTo(after == 9 ? AgentRunStatus.SUCCEEDED : AgentRunStatus.TIMEOUT);
    }
  }

  @Test
  void cancellationRevocationAndTimeoutStopBeforeAnotherPage() {
    for (String reason : List.of("cancel", "revoke", "timeout")) {
      var test = new AgentTestHarness();
      test.llm.enqueueToolCall("s", "summarize_conversation", "{\"conversationId\":4,\"range\":\"ALL\",\"limit\":1}");
      test.core.afterPage = () -> {
        switch (reason) {
          case "cancel" -> test.chatService.cancelRun(test.core.requireCurrent(), 1, "cancel");
          case "revoke" -> test.core.conversationMembers.remove(4L);
          case "timeout" -> test.clock.advance(Duration.ofSeconds(901));
        }
      };
      long id = test.startWithEvidence(test.newSession().id(), "总结").runId();
      assertThat(test.core.pages).isOne();
      assertThat(test.llm.callCount()).isOne();
      assertThat(test.run(id).status().name()).isEqualTo(switch (reason) {
        case "cancel" -> "CANCELLED";
        case "timeout" -> "TIMEOUT";
        default -> "FAILED";
      });
      assertThat(test.traceTypes(id)).endsWith("run_finished").containsOnlyOnce("run_finished");
      assertThat(test.events(id).toString()).doesNotContain("COMPLETE");
    }
  }
}
