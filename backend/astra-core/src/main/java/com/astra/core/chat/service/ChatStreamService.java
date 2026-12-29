package com.astra.core.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 聊天 SSE 流：阻塞式写帧（与 Agent SSE 同模式）。事件先落库、事务提交后发布；
 * 心跳为注释帧；客户端断开由 IOException 结束，重连后走 REST 增量拉取兜底。
 */
@Service
public class ChatStreamService {
  private final ChatEventBus bus;
  private final ObjectMapper json;
  private final long heartbeatMs;

  public ChatStreamService(ChatEventBus bus, ObjectMapper json,
                           @Value("${astra.chat.sse-heartbeat-ms:15000}") long heartbeatMs) {
    this.bus = bus;
    this.json = json;
    this.heartbeatMs = heartbeatMs > 0 ? heartbeatMs : 15000L;
  }

  public void stream(long userId, OutputStream out) throws IOException {
    BlockingQueue<ChatEventBus.ChatSseEvent> queue = new LinkedBlockingQueue<>();
    ChatEventBus.Subscription subscription = bus.subscribe(userId, queue::offer);
    try {
      out.write(": connected\n\n".getBytes(StandardCharsets.UTF_8));
      out.flush();
      while (true) {
        ChatEventBus.ChatSseEvent event;
        try {
          event = queue.poll(heartbeatMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
          return;
        }
        if (event == null) {
          out.write(": ping\n\n".getBytes(StandardCharsets.UTF_8));
          out.flush();
          continue;
        }
        out.write(frame(event));
        out.flush();
      }
    } catch (IOException ex) {
      // 客户端断开：结束订阅；事件仍持久化，客户端重连后通过 REST 拉取增量。
      throw ex;
    } catch (RuntimeException ex) {
      throw new IllegalStateException("SSE 流写入失败", ex);
    } finally {
      subscription.close();
    }
  }

  private byte[] frame(ChatEventBus.ChatSseEvent event) {
    String data;
    try {
      data = json.writeValueAsString(java.util.Map.of("type", event.eventName(),
          "payload", event.payload()));
    } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
      throw new IllegalStateException("SSE 事件序列化失败", ex);
    }
    return ("event: " + event.eventName() + "\ndata: " + data + "\n\n")
        .getBytes(StandardCharsets.UTF_8);
  }
}
