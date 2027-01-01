package com.astra.agent.web;

import com.astra.agent.run.AgentTraceEvent;
import com.astra.agent.run.AgentTraceService;
import com.astra.agent.run.AgentTraceType;
import com.astra.agent.runtime.AgentEventBus;
import com.astra.agent.session.AgentRun;
import com.astra.agent.session.AgentRunRepository;
import com.astra.agent.support.AgentJson;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Writes an Agent run SSE stream: replays persisted events with seq &gt; afterSeq, then relays live
 * events from the in-process bus until run_finished. Events are always persisted before publish,
 * so replay + subscription covers disconnected clients without gaps.
 */
@Service
public class AgentSseService {
  private static final long TERMINAL_RACE_WAIT_MS = 200;

  private final AgentEventBus eventBus;
  private final AgentTraceService traces;
  private final AgentRunRepository runs;
  private final ObjectMapper json;
  private final long heartbeatMs;

  public AgentSseService(AgentEventBus eventBus, AgentTraceService traces,
                         AgentRunRepository runs, ObjectMapper json,
                         @Value("${astra.agent.sse-heartbeat-ms:15000}") long heartbeatMs) {
    this.eventBus = eventBus;
    this.traces = traces;
    this.runs = runs;
    this.json = json;
    this.heartbeatMs = heartbeatMs > 0 ? heartbeatMs : 15000L;
  }

  public void stream(long runId, int afterSeq, OutputStream out) {
    stream(runId, afterSeq, out, () -> {});
  }

  void stream(long runId, int afterSeq, OutputStream out, Runnable authorize) {
    BlockingQueue<AgentTraceEvent> queue = new LinkedBlockingQueue<>();
    AgentEventBus.Subscription subscription = eventBus.subscribe(runId, queue::offer);
    try {
      int lastSeq = Math.max(0, afterSeq);
      List<AgentTraceEvent> replayed = traces.replay(runId, lastSeq);
      authorize.run();
      for (AgentTraceEvent event : replayed) {
        if (event.seq() <= lastSeq) {
          continue;
        }
        writeFrame(out, event);
        lastSeq = event.seq();
        if (event.type() == AgentTraceType.RUN_FINISHED) {
          return;
        }
      }
      while (true) {
        AgentTraceEvent event = queue.poll();
        while (event != null) {
          if (event.seq() > lastSeq) {
            authorizeLive(event, authorize);
            writeFrame(out, event);
            lastSeq = event.seq();
            if (event.type() == AgentTraceType.RUN_FINISHED) {
              return;
            }
          }
          event = queue.poll();
        }
        AgentRun run = runs.findById(runId).orElse(null);
        if (run == null) {
          return;
        }
        if (run.status().terminal()) {
          // A terminal status is written just before run_finished; wait briefly for that event.
          AgentTraceEvent tail = queue.poll(TERMINAL_RACE_WAIT_MS, TimeUnit.MILLISECONDS);
          if (tail == null) {
            return;
          }
          if (tail.seq() > lastSeq) {
            authorizeLive(tail, authorize);
            writeFrame(out, tail);
            lastSeq = tail.seq();
            if (tail.type() == AgentTraceType.RUN_FINISHED) {
              return;
            }
          }
          continue;
        }
        AgentTraceEvent live = queue.poll(heartbeatMs, TimeUnit.MILLISECONDS);
        if (live == null) {
          out.write(": ping\n\n".getBytes(StandardCharsets.UTF_8));
          out.flush();
          continue;
        }
        if (live.seq() > lastSeq) {
          authorizeLive(live, authorize);
          writeFrame(out, live);
          lastSeq = live.seq();
          if (live.type() == AgentTraceType.RUN_FINISHED) {
            return;
          }
        }
      }
    } catch (com.astra.common.error.BusinessException revoked) {
      // Headers are committed. Close without sending the now inaccessible frame.
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    } catch (IOException ex) {
      // Client disconnected; the run keeps executing and persists every event for replay.
    } finally {
      subscription.close();
    }
  }

  private static void authorizeLive(AgentTraceEvent event, Runnable authorize) {
    switch (event.type()) {
      case TEXT_DELTA, TEXT, TOOL_CALL, TOOL_RESULT, APPROVAL_REQUIRED -> authorize.run();
      default -> { }
    }
  }

  private void writeFrame(OutputStream out, AgentTraceEvent event) throws IOException {
    String frame = "id: " + event.seq() + "\n"
        + "event: " + event.type().wireName() + "\n"
        + "data: " + AgentJson.write(json, event) + "\n\n";
    out.write(frame.getBytes(StandardCharsets.UTF_8));
    out.flush();
  }
}
