package com.astra.agent.tool;

import com.astra.agent.config.AgentProperties;
import com.astra.agent.model.ModelConfigService;
import com.astra.agent.runtime.LlmClient;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.MessageQuery.Message;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class SummarizeConversationTool implements ToolHandler {
  public static final String INACCESSIBLE_MESSAGES = "部分消息不存在或不可访问";

  /** Use persisted counters only. An interrupted run cannot establish a complete snapshot. */
  public static Map<String, Object> interrupted(Map<String, Object> args, long callId,
      List<com.astra.agent.run.AgentTraceEvent> trace, String reason) {
    var coverage = new LinkedHashMap<String, Object>();
    coverage.put("scope", args.containsKey("messageIds") ? "SELECTED"
        : "ALL".equals(args.get("range")) ? "ALL" : "DATE_RANGE");
    coverage.put("state", "PARTIAL");
    coverage.put("reason", reason);
    coverage.put("readCount", 0);
    coverage.put("processedCount", 0);
    for (var event : trace) {
      if (event.payload().get("progress") instanceof Map<?, ?> p
          && p.get("toolCallId") instanceof Number n && n.longValue() == callId) {
        coverage.put("readCount", p.get("readCount"));
        coverage.put("processedCount", p.get("processedCount"));
      }
    }
    return Map.of("data", Map.of("coverage", coverage));
  }
  private static final Comparator<Message> ORDER = Comparator
      .comparing((Message m) -> m.sentAt().toInstant()).thenComparingLong(Message::id);
  private final ConversationQuery conversations;
  private final MessageQuery messages;
  private final MessagePages pages;
  private final Clock clock;
  private final LlmClient llm;
  private final ModelConfigService models;
  private final ObjectMapper json;
  private final AgentProperties limits;
  private final ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 2, 15, TimeUnit.SECONDS,
      new ArrayBlockingQueue<>(8), task -> {
        Thread thread = new Thread(task, "agent-summary");
        thread.setDaemon(true);
        return thread;
      });

  @Autowired
  public SummarizeConversationTool(ConversationQuery conversations, MessageQuery messages,
      Clock clock, LlmClient llm, ModelConfigService models, ObjectMapper json, AgentProperties limits) {
    this(conversations, messages, clock, llm, models, json, limits, MessagePages.core(messages));
  }

  public SummarizeConversationTool(ConversationQuery conversations, MessageQuery messages,
      Clock clock, LlmClient llm, ModelConfigService models, ObjectMapper json, AgentProperties limits,
      MessagePages pages) {
    this.conversations = conversations;
    this.messages = messages;
    this.clock = clock;
    this.llm = llm;
    this.models = models;
    this.json = json;
    this.limits = limits;
    this.pages = pages;
    pool.allowCoreThreadTimeOut(true);
  }

  @PreDestroy
  public void close() { pool.shutdownNow(); }

  public ToolName name() { return ToolName.SUMMARIZE_CONVERSATION; }

  public String description() {
    return "单个会话全文摘要。北京时间默认 TODAY，昨天 YESTERDAY，含今天的 LAST_7_DAYS / LAST_30_DAYS，"
        + "DATE_RANGE 配 fromDate、toDate（yyyy-MM-dd，两端包含），ALL 整个会话。"
        + "指定消息只传已知本会话 messageIds；不得猜 ID、扩窗或自动依据部分结果写入。";
  }

  public Map<String, Object> inputSchema() {
    return ToolSchemas.object(Map.of(
        "conversationId", ToolSchemas.integer(1, null, false),
        "range", Map.of("type", "string", "enum", List.of("TODAY", "YESTERDAY", "LAST_7_DAYS",
            "LAST_30_DAYS", "DATE_RANGE", "SELECTED", "ALL")),
        "fromDate", ToolSchemas.string(10, 10, false),
        "toDate", ToolSchemas.string(10, 10, false),
        "messageIds", ToolSchemas.arrayOf(ToolSchemas.integer(1, null, false), 1, 50),
        "timeRange", ToolSchemas.integer(1, 30, true),
        "limit", ToolSchemas.integer(1, 100, true)), List.of("conversationId"));
  }

  public void validate(CurrentUser actor, Map<String, Object> args) {
    ToolArgumentValidator.validate(inputSchema(), args);
    SummaryWindow.parse(clock, args);
  }

  public ToolExecutionResult execute(ToolContext context, Map<String, Object> args) {
    validate(context.actor(), args);
    var window = SummaryWindow.parse(clock, args);
    long id = ToolArgs.optLong(args, "conversationId");
    var conversation = conversations.requireReadable(context.actor(), id);
    var work = new Work(context, id);
    try {
      work.progress("READ", 0, 0, 0);
      if ("SELECTED".equals(window.scope())) {
        work.check();
        var ids = new LinkedHashSet<>(ToolArgs.optLongList(args, "messageIds"));
        var found = messages.findVisible(context.actor(), ids);
        for (long key : ids) {
          Message m = found.get(key);
          if (m == null || m.id() != key || m.conversationId() != id) {
            throw new BusinessException(ErrorCode.FORBIDDEN, INACCESSIBLE_MESSAGES);
          }
          work.rows.add(m);
        }
        work.rows.sort(ORDER);
      } else {
        Integer limit = ToolArgs.optInt(args, "limit");
        work.read(window, limit == null ? 100 : limit);
      }
      var refs = new ArrayList<ToolReference>();
      refs.add(ToolReference.of(ToolRefType.CONVERSATION, id, conversation.code()));
      Map<String, Object> data = new LinkedHashMap<>();
      int count = work.rows.size();
      if (count > 0) {
        var batches = new SummaryBatches(json, models.loadRuntime(), llm, pool, limits, work::check);
        var digest = batches.summarize(work.rows, work::progress);
        data.put("summary", digest.summary());
        for (var m : work.rows) {
          if (digest.sourceIds().contains(m.id())) {
            refs.add(ToolReference.of(ToolRefType.MESSAGE, m.id(), m.code()));
          }
        }
      }
      work.check();
      work.progress("FINAL", count, 1, 1);
      work.check();
      data.put("coverage", window.coverage(count == 0 ? "EMPTY" : "COMPLETE", count, count, null));
      return ToolExecutionResult.ok(count == 0 ? "范围内无可见消息" : "已完整汇总 " + count + " 条消息", data, refs);
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      String reason = "摘要未完成，已处理 " + work.processed + " 条，未生成完整结论";
      return new ToolExecutionResult(false, reason, Map.of("coverage",
          window.coverage("PARTIAL", work.rows.size(), work.processed, reason)), List.of(), reason);
    }
  }

  private final class Work {
    private final ToolContext context;
    private final long conversation;
    private final List<Message> rows = new ArrayList<>();
    private int processed;

    Work(ToolContext context, long conversation) {
      this.context = context;
      this.conversation = conversation;
    }

    void check() {
      context.checkpoint().run();
      conversations.requireReadable(context.actor(), conversation);
    }

    void progress(String phase, int done, int completed, int total) {
      processed = done;
      Map<String, Object> payload = new LinkedHashMap<>();
      payload.put("toolCallId", context.toolCallId());
      payload.put("phase", phase);
      payload.put("readCount", rows.size());
      payload.put("processedCount", done);
      if (!phase.equals("READ")) {
        payload.put("totalCount", rows.size());
        payload.put("completedBatches", completed);
        payload.put("totalBatches", total);
      }
      context.progress().accept(payload);
    }

    void read(SummaryWindow window, int limit) {
      Set<Long> seen = new HashSet<>();
      Set<String> cursors = new HashSet<>();
      String cursor = null;
      do {
        check();
        var page = pages.read(context.actor(), conversation, window.from(), window.to(), cursor, limit);
        cursor = page.nextCursor();
        if (page.items().size() > limit || page.hasMore() != (cursor != null)
            || cursor != null && (cursor.isBlank() || !cursors.add(cursor) || page.items().isEmpty())) {
          throw new ToolValidationException("分页未推进");
        }
        for (var m : page.items()) {
          if (m.conversationId() != conversation || !seen.add(m.id())
              || !rows.isEmpty() && ORDER.compare(rows.get(rows.size() - 1), m) <= 0
              || window.from() != null && (m.sentAt().isBefore(window.from())
                  || !m.sentAt().isBefore(window.to()))) throw new ToolValidationException("快照不一致");
          rows.add(m);
          // Bound in-memory snapshot by the total text that can possibly fit the call budget.
          units += m.content().length() + 64L;
          if (units > (long) limits.getSummaryMaxCalls() * limits.getSummaryContextTokens()) {
            throw new ToolValidationException("摘要容量已满");
          }
        }
        progress("READ", 0, 0, 0);
      } while (cursor != null);
      Collections.reverse(rows);
    }

    private long units;
  }

  public String summarizeArguments(Map<String, Object> args) {
    return "conversationId=" + ToolArgs.optLong(args, "conversationId")
        + "，指定消息数=" + ToolArgs.optLongList(args, "messageIds").size();
  }
}
