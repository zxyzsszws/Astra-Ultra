package com.astra.core.chat.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;

/** 聊天 SSE 事件进程内总线（P0 单实例）。事件仅在消息事务提交后发布（先落库再推送）。 */
@Component
public class ChatEventBus {
  private final Map<Long, CopyOnWriteArrayList<Subscription>> subscribers =
      new ConcurrentHashMap<>();

  public record ChatSseEvent(String eventName, Object payload) {}

  public Subscription subscribe(long userId, Consumer<ChatSseEvent> listener) {
    Subscription subscription = new Subscription(userId, listener);
    subscribers.computeIfAbsent(userId, ignored -> new CopyOnWriteArrayList<>()).add(subscription);
    return subscription;
  }

  public void publish(long userId, ChatSseEvent event) {
    List<Subscription> list = subscribers.get(userId);
    if (list == null) {
      return;
    }
    for (Subscription subscription : list) {
      if (subscription.active) {
        try {
          subscription.listener.accept(event);
        } catch (RuntimeException ignored) {
          // 损坏的订阅不能影响消息发送与提交。
        }
      }
    }
  }

  public int subscriberCount(long userId) {
    List<Subscription> list = subscribers.get(userId);
    return list == null ? 0 : (int) list.stream().filter(s -> s.active).count();
  }

  public final class Subscription implements AutoCloseable {
    private final long userId;
    private final Consumer<ChatSseEvent> listener;
    private volatile boolean active = true;

    private Subscription(long userId, Consumer<ChatSseEvent> listener) {
      this.userId = userId;
      this.listener = listener;
    }

    @Override
    public void close() {
      if (!active) {
        return;
      }
      active = false;
      List<Subscription> list = subscribers.get(userId);
      if (list != null) {
        list.remove(this);
        if (list.isEmpty()) {
          subscribers.remove(userId, list);
        }
      }
    }
  }
}
