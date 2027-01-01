package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.astra.agent.run.AgentTraceEvent;
import com.astra.agent.run.AgentTraceType;
import com.astra.agent.runtime.AgentEventBus;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.web.AgentSseService;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** SSE frame contract, afterSeq replay, live delivery, heartbeat and persistence-before-publish. */
class AgentSseTest {
  private record Frame(int id, String event, JsonNode data) {}

  private static String text(ByteArrayOutputStream out) {
    return out.toString(StandardCharsets.UTF_8);
  }

  private static List<Frame> parseFrames(String output, AgentTestHarness h) throws Exception {
    List<Frame> frames = new ArrayList<>();
    for (String block : output.split("\n\n")) {
      if (block.isBlank() || block.startsWith(": ping")) {
        continue;
      }
      String id = null;
      String event = null;
      String data = null;
      for (String line : block.split("\n")) {
        if (line.startsWith("id: ")) {
          id = line.substring(4);
        } else if (line.startsWith("event: ")) {
          event = line.substring(7);
        } else if (line.startsWith("data: ")) {
          data = line.substring(6);
        }
      }
      assertThat(id).as("frame id in %s", block).isNotNull();
      assertThat(event).as("frame event in %s", block).isNotNull();
      assertThat(data).as("frame data in %s", block).isNotNull();
      frames.add(new Frame(Integer.parseInt(id), event, h.json.readTree(data)));
    }
    return frames;
  }

  private static void awaitSubscriber(AgentEventBus bus, long runId) throws Exception {
    long deadline = System.currentTimeMillis() + 3000L;
    while (bus.subscriberCount(runId) == 0) {
      if (System.currentTimeMillis() > deadline) {
        throw new AssertionError("SSE subscriber was not registered in time");
      }
      Thread.sleep(5L);
    }
  }

  @Test
  void completedRunReplaysAllEventsAndAfterSeqOnlyNewerFrames() throws Exception {
    AgentTestHarness h = new AgentTestHarness();
    AgentViewsHolder.Views views = new AgentViewsHolder.Views(h);
    h.llm.enqueueText("流式完成");
    AgentViewsHolder.RunHandle created = views.start("SSE 回放");

    String output = text(stream(h, created.runId(), 0));
    List<Frame> frames = parseFrames(output, h);
    List<AgentTraceEvent> persisted = h.events(created.runId());
    assertThat(persisted).hasSize(5);
    assertThat(frames).hasSize(persisted.size());
    for (int i = 0; i < frames.size(); i++) {
      Frame frame = frames.get(i);
      AgentTraceEvent expected = persisted.get(i);
      assertThat(frame.id()).isEqualTo(expected.seq());
      assertThat(frame.event()).isEqualTo(expected.type().wireName());
      assertThat(frame.data().get("runId").asLong()).isEqualTo(expected.runId());
      assertThat(frame.data().get("seq").asInt()).isEqualTo(expected.seq());
      assertThat(frame.data().get("type").asText()).isEqualTo(expected.type().wireName());
      assertThat(frame.data().get("createdAt").asText()).isNotBlank();
      assertThat(frame.data().get("payload").isObject()).isTrue();
    }
    // Exact frame wire format: id, event, data followed by blank line.
    assertThat(output).startsWith("id: 1\nevent: run_started\ndata: {")
        .contains("\n\nid: 2\nevent: status\n")
        .endsWith("\n\n");

    // afterSeq replay replays only seq > N and stops at run_finished.
    String after3 = text(stream(h, created.runId(), 3));
    List<Frame> newer = parseFrames(after3, h);
    assertThat(newer).extracting(Frame::id).containsExactly(4, 5);
    assertThat(newer).extracting(Frame::event).containsExactly("text", "run_finished");

    // At or beyond the last seq nothing is replayed.
    assertThat(text(stream(h, created.runId(), 5))).isEmpty();
    assertThat(text(stream(h, created.runId(), 99))).isEmpty();
  }

  private static ByteArrayOutputStream stream(AgentTestHarness h, long runId, int afterSeq) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    h.sseService.stream(runId, afterSeq, out);
    return out;
  }

  @Test
  void waitingRunStreamReplaysSendsHeartbeatThenDeliversLiveEventsUntilFinished()
      throws Exception {
    AgentTestHarness h = new AgentTestHarness();
    AgentViewsHolder.Views views = new AgentViewsHolder.Views(h);
    h.llm.enqueueToolCall("cq", "create_question",
        "{\"eventId\":2,\"title\":\"等待审批\",\"questionText\":\"是否创建？\","
            + "\"sourceMessageIds\":[]}");
    AgentViewsHolder.RunHandle created = views.start("实时流");
    long runId = created.runId();
    AgentSseService sse = new AgentSseService(h.eventBus, h.traces, h.runs, h.json, 30L);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    Thread thread = new Thread(() -> sse.stream(runId, 3, out), "sse-test");
    thread.start();
    try {
      awaitSubscriber(h.eventBus, runId);
      // Wait long enough for replay + at least one heartbeat while WAITING_APPROVAL.
      Thread.sleep(140L);
      assertThat(h.run(runId).status()).isEqualTo(AgentRunStatus.WAITING_APPROVAL);
      h.llm.enqueueText("审批后继续输出");
      h.approvalService.confirm(h.core.requireCurrent(),
          h.approvals.findByToolCallId(h.toolCalls.findByRunId(runId).get(0).id())
              .orElseThrow().id(), "req_sse_confirm");
      thread.join(3000L);
      assertThat(thread.isAlive()).isFalse();
    } finally {
      if (thread.isAlive()) {
        thread.interrupt();
      }
    }

    String output = text(out);
    assertThat(output).contains(": ping\n\n");
    List<Frame> frames = parseFrames(output, h);
    // afterSeq=3 skipped run_started/status/tool_call; replay begins with approval_required (seq 4).
    assertThat(frames).extracting(Frame::id).containsExactly(4, 5, 6, 7, 8, 9);
    assertThat(frames).extracting(Frame::event).containsExactly(
        "approval_required", "approval_decided", "tool_result", "text_delta", "text",
        "run_finished");
    List<Integer> ids = frames.stream().map(Frame::id).toList();
    assertThat(ids).isSorted().doesNotHaveDuplicates();
    assertThat(h.eventBus.subscriberCount(runId)).isZero();
  }

  @Test
  void traceServicePersistsBeforePublishingAndPublishesAfterCommit() {
    AgentTestHarness h = new AgentTestHarness();
    long runId = 501L;
    List<AgentTraceEvent> published = new CopyOnWriteArrayList<>();
    List<Boolean> persistedAtPublish = new CopyOnWriteArrayList<>();
    AgentEventBus.Subscription subscription = h.eventBus.subscribe(runId, event -> {
      published.add(event);
      persistedAtPublish.add(h.traceEvents.findByRunId(runId).contains(event));
    });
    try {
      AgentTraceEvent first = h.traces.append(runId, AgentTraceType.RUN_STARTED,
          Map.of("runId", runId, "sessionId", 7L));
      AgentTraceEvent second = h.traces.append(runId, AgentTraceType.STATUS,
          Map.of("status", "thinking"));

      assertThat(first.seq()).isEqualTo(1);
      assertThat(second.seq()).isEqualTo(2);
      assertThat(published).containsExactly(first, second);
      assertThat(persistedAtPublish).containsExactly(true, true);
      assertThat(h.traces.replay(runId, 0)).containsExactly(first, second);
      assertThat(h.traces.replay(runId, 1)).containsExactly(second);
      assertThat(h.traces.replay(runId, -1)).containsExactly(first, second);
    } finally {
      subscription.close();
    }
    assertThat(h.eventBus.subscriberCount(runId)).isZero();

    long txRunId = 502L;
    List<AgentTraceEvent> txPublished = new ArrayList<>();
    AgentEventBus.Subscription txSub = h.eventBus.subscribe(txRunId, txPublished::add);
    TransactionSynchronizationManager.initSynchronization();
    try {
      AgentTraceEvent event = h.traces.append(txRunId, AgentTraceType.STATUS,
          Map.of("status", "thinking"));
      // Persisted immediately, but not visible to live subscribers before commit.
      assertThat(h.traceEvents.findByRunId(txRunId)).containsExactly(event);
      assertThat(txPublished).isEmpty();
      List<TransactionSynchronization> syncs =
          TransactionSynchronizationManager.getSynchronizations();
      assertThat(syncs).hasSize(1);
      syncs.forEach(TransactionSynchronization::afterCommit);
      assertThat(txPublished).containsExactly(event);
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
      txSub.close();
    }
  }

  @Test
  void brokenSubscriberDoesNotPreventOtherSubscribersOrPersistence() {
    AgentTestHarness h = new AgentTestHarness();
    long runId = 503L;
    List<AgentTraceEvent> good = new ArrayList<>();
    var broken = h.eventBus.subscribe(runId, event -> {
      throw new IllegalStateException("client closed");
    });
    var healthy = h.eventBus.subscribe(runId, good::add);
    try {
      AgentTraceEvent event = h.traces.append(runId, AgentTraceType.RUN_FINISHED,
          Map.of("status", "CANCELLED"));
      assertThat(good).containsExactly(event);
      assertThat(h.traceEvents.findByRunId(runId)).containsExactly(event);

      broken.close();
      broken.close();
      assertThat(h.eventBus.subscriberCount(runId)).isEqualTo(1);
    } finally {
      broken.close();
      healthy.close();
    }
    assertThat(h.eventBus.subscriberCount(runId)).isZero();
  }

  /** Small holder avoiding a dependency on harness-internal view helpers in stream tests. */
  private static final class AgentViewsHolder {
    static final class Views {
      private final AgentTestHarness h;

      Views(AgentTestHarness h) {
        this.h = h;
      }

      RunHandle start(String prompt) {
        var session = h.newSession();
        var created = h.startRun(session.id(), prompt);
        return new RunHandle(created.runId());
      }
    }

    record RunHandle(long runId) {}
  }

  @Test
  void guessedMessageIdsStopAtThreeAndReplayTheExactErrorAndFinishFrames() throws Exception {
    AgentTestHarness h = new AgentTestHarness();
    for (String ids : List.of("9202,9203,9204", "900,9203", "9204")) {
      h.llm.enqueueToolCall("guess", "summarize_conversation",
          "{\"conversationId\":4,\"messageIds\":[" + ids + "]}");
    }
    h.llm.enqueueText("不应调用");
    long id = h.startRun(h.newSession().id(), "摘取进展").runId();
    assertThat(h.llm.callCount()).isEqualTo(3);
    assertThat(h.run(id).status()).isEqualTo(AgentRunStatus.FAILED);
    var frames = parseFrames(text(stream(h, id, 0)), h);
    assertThat(frames).extracting(Frame::event).containsExactly("run_started", "status",
        "tool_call", "tool_result", "tool_call", "tool_result", "tool_call", "tool_result",
        "error", "run_finished");
    assertThat(frames.get(7).data().at("/payload/resultSummary").asText())
        .isEqualTo("部分消息不存在或不可访问");
    assertThat(frames.get(8).data().at("/payload/message").asText())
        .isEqualTo("工具重复失败，已停止执行");
    assertThat(frames.get(9).data().at("/payload/status").asText()).isEqualTo("FAILED");
    assertThat(parseFrames(text(stream(h, id, 8)), h)).isEqualTo(frames.subList(8, 10));
    assertThat(text(stream(h, id, 10))).isEmpty();
  }
}
