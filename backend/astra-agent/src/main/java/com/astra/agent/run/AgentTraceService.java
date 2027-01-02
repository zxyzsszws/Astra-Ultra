package com.astra.agent.run;

import com.astra.agent.runtime.AgentEventBus;
import com.astra.agent.support.AgentLocks;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Persists run trace events in run-local seq order, then publishes them to SSE subscribers. */
@Service
public class AgentTraceService {
  private final AgentTraceEventRepository repository;
  private final AgentEventBus eventBus;
  private final AgentLocks locks;
  private final Clock clock;

  public AgentTraceService(AgentTraceEventRepository repository, AgentEventBus eventBus,
                           AgentLocks locks, Clock clock) {
    this.repository = repository;
    this.eventBus = eventBus;
    this.locks = locks;
    this.clock = clock;
  }

  public AgentTraceEvent append(long runId, AgentTraceType type, Map<String, Object> payload) {
    return locks.withLock(AgentLocks.runKey(runId), () -> {
      int seq = repository.maxSeq(runId) + 1;
      OffsetDateTime now = OffsetDateTime.now(clock);
      AgentTraceEvent event = new AgentTraceEvent(runId, seq, type, normalize(payload), now);
      repository.insert(event);
      publishAfterCommit(event);
      return event;
    });
  }

  public List<AgentTraceEvent> replay(long runId, int afterSeq) {
    if (afterSeq < 0) {
      return repository.findByRunId(runId);
    }
    return repository.findByRunIdAfterSeq(runId, afterSeq);
  }

  public List<AgentTraceEvent> list(long runId) {
    return repository.findByRunId(runId);
  }

  /** History permissions need only the terminal frame, not every prior text delta. */
  public List<AgentTraceEvent> tail(long runId) {
    int last = repository.maxSeq(runId);
    return last == 0 ? List.of() : repository.findByRunIdAfterSeq(runId, last - 1);
  }

  private void publishAfterCommit(AgentTraceEvent event) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          eventBus.publish(event);
        }
      });
    } else {
      eventBus.publish(event);
    }
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> normalize(Map<String, Object> payload) {
    Map<String, Object> result = new LinkedHashMap<>();
    if (payload == null) {
      return result;
    }
    for (Map.Entry<String, Object> entry : payload.entrySet()) {
      result.put(entry.getKey(), normalizeValue(entry.getValue()));
    }
    return result;
  }

  private static Object normalizeValue(Object value) {
    if (value instanceof OffsetDateTime time) {
      return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(time);
    }
    if (value instanceof Map<?, ?> map) {
      Map<String, Object> copy = new LinkedHashMap<>();
      for (Map.Entry<?, ?> e : map.entrySet()) {
        copy.put(String.valueOf(e.getKey()), normalizeValue(e.getValue()));
      }
      return copy;
    }
    if (value instanceof List<?> list) {
      List<Object> copy = new ArrayList<>();
      for (Object item : list) {
        copy.add(normalizeValue(item));
      }
      return copy;
    }
    return value;
  }
}
