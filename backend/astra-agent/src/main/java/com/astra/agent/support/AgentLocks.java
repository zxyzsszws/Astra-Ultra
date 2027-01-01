package com.astra.agent.support;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/** In-process lock registry used to serialize state transitions; DB conditional updates remain authoritative. */
@Component
public final class AgentLocks {
  private final ConcurrentHashMap<String, ReentrantLock> locks = new ConcurrentHashMap<>();

  public ReentrantLock lock(String key) {
    return locks.computeIfAbsent(key, ignored -> new ReentrantLock());
  }

  public <T> T withLock(String key, Supplier<T> action) {
    ReentrantLock lock = lock(key);
    lock.lock();
    try {
      return action.get();
    } finally {
      lock.unlock();
    }
  }

  public void withLock(String key, Runnable action) {
    withLock(key, () -> {
      action.run();
      return null;
    });
  }

  public static String sessionKey(long sessionId) {
    return "session:" + sessionId;
  }

  public static String runKey(long runId) {
    return "run:" + runId;
  }

  public static String approvalKey(long approvalId) {
    return "approval:" + approvalId;
  }
}
