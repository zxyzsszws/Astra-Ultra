package com.astra.agent.tool;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.MessageQuery;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class SummarizeConversationTool implements ToolHandler {
  public static final String INACCESSIBLE_MESSAGES = "部分消息不存在或不可访问";

  private final ConversationQuery conversations;
  private final MessageQuery messages;
  private final Clock clock;

  public SummarizeConversationTool(ConversationQuery conversations, MessageQuery messages, Clock clock) {
    this.conversations = conversations;
    this.messages = messages;
    this.clock = clock;
  }

  @Override
  public ToolName name() {
    return ToolName.SUMMARIZE_CONVERSATION;
  }

  @Override
  public String description() {
    return "读取当前用户所在会话的可见消息，按用户指定的 timeRange（近 N 天）或 messageIds 总结。"
        + "messageIds 仅用目标会话已知可见的内部消息 ID，严禁猜测。不可擅自扩大时间范围。"
        + "仅依据 messages 正文和对应 refs 作答，readMessageIds 仅表示工具读取的 ID。"
        + "PARTIAL 须说明仅覆盖 shownCount 条摘录；EMPTY 明确无可见消息，不改范围重试。";
  }

  @Override
  public Map<String, Object> inputSchema() {
    Map<String, Object> properties = new LinkedHashMap<>();
    properties.put("conversationId", ToolSchemas.integer(1, null, false));
    properties.put("messageIds", ToolSchemas.arrayOf(ToolSchemas.integer(1, null, false), 1, 50));
    properties.put("timeRange", ToolSchemas.integer(1, 365, true));
    properties.put("limit", ToolSchemas.integer(1, 100, true));
    return ToolSchemas.object(properties, List.of("conversationId"));
  }

  @Override
  public void validate(CurrentUser actor, Map<String, Object> arguments) {
    Long conversationId = ToolArgs.optLong(arguments, "conversationId");
    if (conversationId == null) {
      throw new ToolValidationException("缺少 conversationId");
    }
  }

  @Override
  public ToolExecutionResult execute(ToolContext context, Map<String, Object> arguments) {
    CurrentUser actor = context.actor();
    long conversationId = ToolArgs.optLong(arguments, "conversationId");
    List<Long> messageIds = ToolArgs.optLongList(arguments, "messageIds");
    Integer timeRange = ToolArgs.optInt(arguments, "timeRange");
    Integer requestedLimit = ToolArgs.optInt(arguments, "limit");
    int limit = requestedLimit == null ? 60 : requestedLimit;
    ConversationQuery.Conversation conversation = conversations.requireReadable(actor, conversationId);

    OffsetDateTime to = timeRange == null ? null : OffsetDateTime.now(clock);
    OffsetDateTime from = to == null ? null : to.minusDays(timeRange);
    List<MessageQuery.Message> selected;
    boolean partial;
    List<ToolReference> refs = new ArrayList<>();
    refs.add(ToolReference.of(ToolRefType.CONVERSATION, conversation.id(), conversation.code()));
    if (!messageIds.isEmpty()) {
      Set<Long> idSet = new LinkedHashSet<>(messageIds);
      Map<Long, MessageQuery.Message> visible = messages.findVisible(actor, idSet);
      for (long id : idSet) {
        MessageQuery.Message message = visible.get(id);
        if (message == null || message.id() != id || message.conversationId() != conversationId) {
          throw new BusinessException(ErrorCode.FORBIDDEN, INACCESSIBLE_MESSAGES);
        }
      }
      selected = idSet.stream().map(visible::get)
          .filter(message -> from == null || (!message.sentAt().isBefore(from)
              && message.sentAt().isBefore(to)))
          .sorted(Comparator.comparingLong(MessageQuery.Message::id)).toList();
      partial = selected.size() > limit;
      if (partial) {
        selected = selected.subList(selected.size() - limit, selected.size());
      }
    } else {
      selected = messages.visibleMessages(actor, conversationId, Set.of(), from, to, limit);
      // A full page does not prove exhaustion without a cursor or a total count.
      partial = selected.size() == limit;
    }

    List<Map<String, Object>> items = new ArrayList<>();
    for (MessageQuery.Message message : selected) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", message.id());
      item.put("code", message.code());
      item.put("senderId", message.senderId());
      item.put("senderName", message.senderName());
      item.put("sentAt", message.sentAt());
      String content = message.content();
      if (content.length() > 500) {
        content = content.substring(0, Character.isHighSurrogate(content.charAt(499)) ? 499 : 500);
        item.put("contentTruncated", true);
        partial = true;
      }
      item.put("content", content);
      items.add(item);
      refs.add(ToolReference.of(ToolRefType.MESSAGE, message.id(), message.code()));
    }
    Map<String, Object> data = new LinkedHashMap<>();
    Map<String, Object> conversationData = new LinkedHashMap<>();
    conversationData.put("id", conversation.id());
    conversationData.put("code", conversation.code());
    conversationData.put("name", conversation.name());
    data.put("conversation", conversationData);
    data.put("messages", items);
    data.put("timeRange", timeRange);
    data.put("fromInclusive", from);
    data.put("toExclusive", to);
    data.put("readMessageIds", selected.stream().map(MessageQuery.Message::id).toList());
    data.put("readCount", items.size());
    data.put("coverage", items.isEmpty() ? "EMPTY" : partial ? "PARTIAL" : "COMPLETE");
    data.put("incomplete", partial);
    String scope = timeRange == null ? "" : "近" + timeRange + "天";
    String summary = "会话 " + conversation.code() + " " + scope
        + (items.isEmpty() ? "范围内无可见消息" : "已读取 " + items.size() + " 条可见消息")
        + (partial ? "（仅部分覆盖）" : "");
    return ToolExecutionResult.ok(summary, data, refs);
  }

  @Override
  public String summarizeArguments(Map<String, Object> arguments) {
    Long conversationId = ToolArgs.optLong(arguments, "conversationId");
    List<Long> ids = ToolArgs.optLongList(arguments, "messageIds");
    Integer timeRange = ToolArgs.optInt(arguments, "timeRange");
    StringBuilder text = new StringBuilder("conversationId=").append(conversationId);
    if (!ids.isEmpty()) {
      text.append("，messageIds=").append(ids);
    }
    if (timeRange != null) {
      text.append("，timeRange=近").append(timeRange).append("天");
    }
    return text.toString();
  }
}
