package com.astra.agent.tool;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.MessageQuery;
import com.astra.workbench.api.WorkbenchQueryService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Generates a deterministic, evidence-based draft only; it never calls MessageCommand. */
@Component
public class DraftReplyTool implements ToolHandler {
  private final WorkbenchQueryService workbench;
  private final ConversationQuery conversations;
  private final MessageQuery messages;

  public DraftReplyTool(WorkbenchQueryService workbench, ConversationQuery conversations,
                        MessageQuery messages) {
    this.workbench = workbench;
    this.conversations = conversations;
    this.messages = messages;
  }

  @Override
  public ToolName name() {
    return ToolName.DRAFT_REPLY;
  }

  @Override
  public String description() {
    return "基于当前用户可见的事件或会话上下文生成回复/说明草稿，附可见证据编号；只生成草稿，不发送消息。";
  }

  @Override
  public Map<String, Object> inputSchema() {
    Map<String, Object> properties = new LinkedHashMap<>();
    properties.put("eventId", ToolSchemas.integer(1, null, true));
    properties.put("conversationId", ToolSchemas.integer(1, null, true));
    properties.put("context", ToolSchemas.string(null, 100, true));
    properties.put("purpose", ToolSchemas.string(null, 200, true));
    properties.put("tone", ToolSchemas.string(null, 60, true));
    return ToolSchemas.object(properties, List.of());
  }

  @Override
  public void validate(CurrentUser actor, Map<String, Object> arguments) {
    Long eventId = ToolArgs.optLong(arguments, "eventId");
    Long conversationId = ToolArgs.optLong(arguments, "conversationId");
    if (eventId == null && conversationId == null && ToolArgs.optString(arguments, "context") == null) {
      throw new ToolValidationException("必须提供 eventId、conversationId 或 context");
    }
  }

  @Override
  public ToolExecutionResult execute(ToolContext context, Map<String, Object> arguments) {
    CurrentUser actor = context.actor();
    Long eventId = ToolArgs.optLong(arguments, "eventId");
    Long conversationId = ToolArgs.optLong(arguments, "conversationId");
    String rawContext = ToolArgs.optString(arguments, "context");
    if (eventId == null && conversationId == null && rawContext != null) {
      if (rawContext.toUpperCase().startsWith("EVENT:")) {
        eventId = parseId(rawContext.substring(6));
      } else if (rawContext.toUpperCase().startsWith("CONVERSATION:")) {
        conversationId = parseId(rawContext.substring(13));
      } else {
        throw new ToolValidationException("context 请使用 EVENT:<id> 或 CONVERSATION:<id>");
      }
    }
    String purpose = ToolArgs.optString(arguments, "purpose");
    String tone = ToolArgs.optString(arguments, "tone");
    List<ToolReference> refs = new ArrayList<>();
    List<Map<String, Object>> citations = new ArrayList<>();
    Map<String, Object> data = new LinkedHashMap<>();
    String draft;
    if (eventId != null) {
      WorkbenchQueryService.Event event = workbench.analyzeEvent(actor, eventId);
      refs.add(ToolReference.of(ToolRefType.EVENT, event.id(), event.code()));
      Map<String, Object> eventData = new LinkedHashMap<>();
      eventData.put("id", event.id());
      eventData.put("code", event.code());
      eventData.put("title", event.title());
      eventData.put("progressSummary", event.progressSummary());
      eventData.put("nextStep", event.nextStep());
      eventData.put("evidenceMessageIds", event.evidenceMessageIds());
      data.put("event", eventData);
      Set<Long> evidenceIds = Set.copyOf(event.evidenceMessageIds());
      if (!evidenceIds.isEmpty()) {
        Map<Long, MessageQuery.Message> visible = messages.findVisible(actor, evidenceIds);
        for (MessageQuery.Message message : visible.values()) {
          Map<String, Object> citation = new LinkedHashMap<>();
          citation.put("id", message.id());
          citation.put("code", message.code());
          citation.put("senderName", message.senderName());
          citation.put("sentAt", message.sentAt());
          citation.put("snippet", ToolArgs.truncate(message.content(), 160));
          citations.add(citation);
          refs.add(ToolReference.of(ToolRefType.MESSAGE, message.id(), message.code()));
        }
      }
      StringBuilder text = new StringBuilder();
      if (purpose != null) {
        text.append("关于「").append(ToolArgs.truncate(purpose, 60)).append("」：");
      }
      text.append("事件 ").append(event.code()).append("（").append(event.title()).append("）");
      if (event.progressSummary() != null && !event.progressSummary().isBlank()) {
        text.append("当前进展：").append(event.progressSummary()).append("；");
      }
      if (event.nextStep() != null && !event.nextStep().isBlank()) {
        text.append("下一步：").append(event.nextStep()).append("；");
      }
      if (!citations.isEmpty()) {
        text.append("依据消息：");
        for (Map<String, Object> c : citations) {
          text.append("#").append(c.get("code")).append(" ");
        }
      }
      if (tone != null) {
        text.append("（语气：").append(ToolArgs.truncate(tone, 30)).append("）");
      }
      draft = text.toString().trim();
    } else {
      long convId = conversationId;
      ConversationQuery.Conversation conversation = conversations.requireReadable(actor, convId);
      refs.add(ToolReference.of(ToolRefType.CONVERSATION, conversation.id(), conversation.code()));
      List<MessageQuery.Message> recent = messages.visibleMessages(actor, convId, Set.of(), null, null, 10);
      for (MessageQuery.Message message : recent) {
        Map<String, Object> citation = new LinkedHashMap<>();
        citation.put("id", message.id());
        citation.put("code", message.code());
        citation.put("senderName", message.senderName());
        citation.put("sentAt", message.sentAt());
        citation.put("snippet", ToolArgs.truncate(message.content(), 160));
        citations.add(citation);
        refs.add(ToolReference.of(ToolRefType.MESSAGE, message.id(), message.code()));
      }
      Map<String, Object> conversationData = new LinkedHashMap<>();
      conversationData.put("id", conversation.id());
      conversationData.put("code", conversation.code());
      conversationData.put("name", conversation.name());
      data.put("conversation", conversationData);
      StringBuilder text = new StringBuilder();
      if (purpose != null) {
        text.append("关于「").append(ToolArgs.truncate(purpose, 60)).append("」：");
      }
      text.append("会话 ").append(conversation.code()).append(" 相关情况如下，");
      if (citations.isEmpty()) {
        text.append("当前范围内暂无可见消息，请补充信息。");
      } else {
        text.append("近期可见消息 ").append(citations.size()).append(" 条，请结合引用消息确认后回复。");
      }
      if (tone != null) {
        text.append("（语气：").append(ToolArgs.truncate(tone, 30)).append("）");
      }
      draft = text.toString().trim();
    }
    if (purpose != null) data.put("purpose", ToolArgs.truncate(purpose, 200));
    if (tone != null) data.put("tone", ToolArgs.truncate(tone, 60));
    data.put("draft", draft);
    data.put("citations", citations);
    data.put("sent", false);
    if (purpose == null) {
      // no-op: purpose optional
    }
    return ToolExecutionResult.ok("已生成回复草稿（未发送）", data, refs);
  }

  private static long parseId(String text) {
    try {
      long id = Long.parseLong(text.trim());
      if (id <= 0) throw new NumberFormatException();
      return id;
    } catch (NumberFormatException ex) {
      throw new ToolValidationException("context 中的编号无效");
    }
  }

  @Override
  public String summarizeArguments(Map<String, Object> arguments) {
    StringBuilder text = new StringBuilder();
    Long eventId = ToolArgs.optLong(arguments, "eventId");
    Long conversationId = ToolArgs.optLong(arguments, "conversationId");
    String context = ToolArgs.optString(arguments, "context");
    if (eventId != null) text.append("eventId=").append(eventId);
    if (conversationId != null) {
      if (!text.isEmpty()) text.append("，");
      text.append("conversationId=").append(conversationId);
    }
    if (context != null) {
      if (!text.isEmpty()) text.append("，");
      text.append("context=").append(ToolArgs.truncate(context, 40));
    }
    String purpose = ToolArgs.optString(arguments, "purpose");
    if (purpose != null) text.append("，purpose=").append(ToolArgs.truncate(purpose, 60));
    return text.toString();
  }
}
