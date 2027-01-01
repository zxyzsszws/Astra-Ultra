package com.astra.agent.runtime;

import com.astra.agent.run.AgentTraceEvent;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;

/** In-process pub/sub for already-persisted trace events (P0 single instance). */
@Component
public class AgentEventBus {
  private final Map<Long, CopyOnWriteArrayList<Subscription>> subscribers =
      new ConcurrentHashMap<>();

  public Subscription subscribe(long runId, Consumer<AgentTraceEvent> listener) {
    Subscription subscription = new Subscription(runId, listener);
    subscribers.computeIfAbsent(runId, ignored -> new CopyOnWriteArrayList<>()).add(subscription);
    return subscription;
  }

  public void publish(AgentTraceEvent event) {
    List<Subscription> list = subscribers.get(event.runId());
    if (list == null) {
      return;
    }
    for (Subscription subscription : list) {
      if (subscription.active) {
        try {
          subscription.listener.accept(event);
        } catch (RuntimeException ignored) {
          // A broken SSE subscriber must not break run execution or persistence.
        }
      }
    }
  }

  public int subscriberCount(long runId) {
    List<Subscription> list = subscribers.get(runId);
    return list == null ? 0 : (int) list.stream().filter(s -> s.active).count();
  }

  public final class Subscription implements AutoCloseable {
    private final long runId;
    private final Consumer<AgentTraceEvent> listener;
    private volatile boolean active = true;

    private Subscription(long runId, Consumer<AgentTraceEvent> listener) {
      this.runId = runId;
      this.listener = listener;
    }

    @Override
    public void close() {
      if (!active) {
        return;
      }
      active = false;
      List<Subscription> list = subscribers.get(runId);
      if (list != null) {
        list.remove(this);
        if (list.isEmpty()) {
          subscribers.remove(runId, list);
        }
      }
    }
  }
}
