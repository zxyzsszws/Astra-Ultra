package com.astra.agent.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * OpenAI-compatible streaming Chat Completions client. Reads SSE data lines and converts them to
 * {@link LlmStreamEvent}. Never logs request bodies, upstream bodies or credentials.
 */
@Component
public class OpenAiLlmClient implements LlmClient {
  private final ObjectMapper json;
  private final java.util.concurrent.ScheduledThreadPoolExecutor deadlines =
      new java.util.concurrent.ScheduledThreadPoolExecutor(1, task -> {
        var thread = new Thread(task, "agent-model-deadlines");
        thread.setDaemon(true);
        return thread;
      });

  public OpenAiLlmClient(ObjectMapper json) {
    this.json = json;
    deadlines.setRemoveOnCancelPolicy(true);
  }

  @jakarta.annotation.PreDestroy
  public void shutdown() { deadlines.shutdownNow(); }

  @Override
  public LlmStream stream(LlmConnection connection, LlmRequest request) {
    try {
      String endpoint = endpoint(connection.baseUrl());
      ObjectNode body = buildBody(json, request);
      Duration timeout = Duration.ofSeconds(request.timeoutSeconds());
      HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(endpoint))
          .timeout(timeout)
          .header("Authorization", "Bearer " + connection.apiKey())
          .header("Content-Type", "application/json")
          .header("Accept", "text/event-stream")
          .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body),
              StandardCharsets.UTF_8))
          .build();
      HttpClient client = HttpClient.newBuilder()
          .connectTimeout(Duration.ofSeconds(Math.min(15, request.timeoutSeconds())))
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();
      long started = System.nanoTime();
      HttpResponse<InputStream> response = client.send(httpRequest,
          HttpResponse.BodyHandlers.ofInputStream());
      if (response.statusCode() < 200 || response.statusCode() >= 300) {
        try (InputStream ignored = response.body()) {
          boolean retryable = response.statusCode() >= 500 || response.statusCode() == 429;
          return failed("模型服务返回错误（HTTP " + response.statusCode() + "）", retryable);
        }
      }
      // HttpRequest.timeout alone stops protecting the call once response headers arrive.
      var stream = new SseStream(response.body(), json);
      stream.deadline = deadlines.schedule(stream::expire, timeout.toNanos() - (System.nanoTime() - started),
          java.util.concurrent.TimeUnit.NANOSECONDS);
      return stream;
    } catch (HttpTimeoutException ex) {
      return failed("模型服务响应超时", true);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return failed("模型调用被中断", false);
    } catch (IOException | RuntimeException ex) {
      return failed("模型服务暂时不可用", true);
    }
  }

  static String endpoint(String baseUrl) {
    String normalized = baseUrl == null ? "" : baseUrl.trim();
    while (normalized.endsWith("/")) {
      normalized = normalized.substring(0, normalized.length() - 1);
    }
    if (normalized.endsWith("/chat/completions")) {
      return normalized;
    }
    return normalized + "/chat/completions";
  }

  static ObjectNode buildBody(ObjectMapper json, LlmRequest request) {
    ObjectNode root = json.createObjectNode();
    root.put("model", request.model());
    root.put("stream", true);
    root.put("temperature", request.temperature());
    root.put("max_tokens", request.maxTokens());
    ArrayNode messages = root.putArray("messages");
    for (LlmMessage message : request.messages()) {
      ObjectNode node = messages.addObject();
      node.put("role", message.role().name().toLowerCase());
      node.put("content", message.content());
      if (message.toolCallId() != null) {
        node.put("tool_call_id", message.toolCallId());
      }
      if (message.toolName() != null && message.role() == LlmMessage.Role.TOOL) {
        node.put("name", message.toolName());
      }
      if (!message.toolCalls().isEmpty()) {
        ArrayNode calls = node.putArray("tool_calls");
        for (LlmToolCall call : message.toolCalls()) {
          ObjectNode c = calls.addObject();
          c.put("id", call.id());
          c.put("type", "function");
          ObjectNode fn = c.putObject("function");
          fn.put("name", call.name());
          fn.put("arguments", call.argumentsJson());
        }
      }
    }
    if (!request.tools().isEmpty()) {
      ArrayNode tools = root.putArray("tools");
      for (LlmToolDefinition def : request.tools()) {
        ObjectNode t = tools.addObject();
        t.put("type", "function");
        ObjectNode fn = t.putObject("function");
        fn.put("name", def.name());
        fn.put("description", def.description());
        fn.set("parameters", json.valueToTree(def.inputSchema()));
      }
      root.put("tool_choice", "auto");
    }
    return root;
  }

  private static LlmClient.LlmStream failed(String message, boolean retryable) {
    return new LlmClient.LlmStream() {
      private boolean emitted;

      @Override
      public LlmStreamEvent nextEvent() {
        if (emitted) {
          return null;
        }
        emitted = true;
        return new LlmStreamEvent.Failed("LLM_UPSTREAM_ERROR", message, retryable);
      }

      @Override
      public void close() {
        emitted = true;
      }
    };
  }

  private static final class SseStream implements LlmClient.LlmStream {
    private final BufferedReader reader;
    private final ObjectMapper json;
    private final Deque<LlmStreamEvent> events = new ArrayDeque<>();
    private final InputStream raw;
    private volatile boolean done;
    private volatile boolean expired;
    private java.util.concurrent.ScheduledFuture<?> deadline;
    private boolean completedEmitted;

    SseStream(InputStream raw, ObjectMapper json) {
      this.raw = raw;
      this.reader = new BufferedReader(new InputStreamReader(raw, StandardCharsets.UTF_8));
      this.json = json;
    }

    @Override
    public LlmStreamEvent nextEvent() {
      while (events.isEmpty() && !done) {
        readNextBlock();
      }
      if (expired) return new LlmStreamEvent.Failed("LLM_UPSTREAM_ERROR", "模型响应超时", true);
      return events.pollFirst();
    }

    private void readNextBlock() {
      try {
        String line;
        StringBuilder data = new StringBuilder();
        boolean hasData = false;
        while ((line = reader.readLine()) != null) {
          if (line.isEmpty()) {
            if (hasData) {
              parseData(data.toString());
              return;
            }
            continue;
          }
          if (line.startsWith(":")) {
            continue;
          }
          if (line.startsWith("data:")) {
            String part = line.substring(5);
            if (part.startsWith(" ")) {
              part = part.substring(1);
            }
            if (hasData) {
              data.append('\n');
            }
            data.append(part);
            hasData = true;
          }
        }
        if (hasData) {
          parseData(data.toString());
        } else {
          // EOF alone is not an upstream finish marker. A truncated selection can still parse.
          events.addLast(new LlmStreamEvent.Failed("LLM_UPSTREAM_ERROR", "模型响应连接中断", true));
          done = true;
        }
      } catch (IOException ex) {
        events.addLast(new LlmStreamEvent.Failed("LLM_UPSTREAM_ERROR", "模型响应连接中断", true));
        done = true;
      }
    }

    private void parseData(String data) {
      if ("[DONE]".equals(data.trim())) {
        finishIfNeeded();
        return;
      }
      try {
        JsonNode root = json.readTree(data);
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
          return;
        }
        JsonNode choice = choices.get(0);
        JsonNode delta = choice.path("delta");
        JsonNode content = delta.path("content");
        if (content.isTextual() && !content.asText().isEmpty()) {
          events.addLast(new LlmStreamEvent.TextDelta(content.asText()));
        }
        JsonNode toolCalls = delta.path("tool_calls");
        if (toolCalls.isArray()) {
          for (JsonNode tc : toolCalls) {
            int index = tc.path("index").asInt(0);
            String id = tc.hasNonNull("id") ? tc.get("id").asText() : null;
            JsonNode fn = tc.path("function");
            String name = fn.hasNonNull("name") ? fn.get("name").asText() : null;
            String args = fn.hasNonNull("arguments") ? fn.get("arguments").asText() : "";
            events.addLast(new LlmStreamEvent.ToolCallDelta(index, id, name, args));
          }
        }
        JsonNode finish = choice.path("finish_reason");
        if (finish.isTextual() && !finish.asText().isEmpty() && !completedEmitted) {
          completedEmitted = true;
          events.addLast(new LlmStreamEvent.Completed(finish.asText()));
          done = true;
        }
      } catch (Exception ex) {
        events.addLast(new LlmStreamEvent.Failed("LLM_UPSTREAM_ERROR", "模型响应解析失败", false));
        done = true;
      }
    }

    private void finishIfNeeded() {
      if (!completedEmitted) {
        completedEmitted = true;
        events.addLast(new LlmStreamEvent.Completed("stop"));
      }
      done = true;
    }

    void expire() {
      expired = true;
      close();
    }

    @Override
    public void close() {
      if (deadline != null) deadline.cancel(false);
      done = true;
      try {
        raw.close();
      } catch (IOException ignored) {
        // Closing a stream must not fail the caller.
      }
    }
  }
}
