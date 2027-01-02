package com.astra.agent.runtime;

import com.astra.agent.run.ToolCall;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.session.AgentContextRef;
import com.astra.agent.tool.QueryWorkbenchTool;
import com.astra.agent.tool.SummarizeConversationTool;
import com.astra.agent.tool.ToolName;
import com.astra.agent.tool.ToolValidationException;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.MessageQuery;
import com.astra.workbench.api.WorkbenchQueryService;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Only server-resolved inputs and successful domain references grant model argument IDs. */
final class RunReferences {
  private final Set<Long> events = new LinkedHashSet<>();
  private final Set<Long> questions = new HashSet<>();
  private final Set<Long> conversations = new HashSet<>();
  private final Set<Long> messages = new HashSet<>();
  private final Set<Long> users = new HashSet<>();
  private boolean unsafeSummary;

  RunReferences(CurrentUser actor, List<AgentContextRef> refs, List<ToolCall> calls,
                WorkbenchQueryService wb, ConversationQuery chat, MessageQuery query) {
    users.add(actor.userId());
    var parents = new java.util.HashMap<Long, WorkbenchQueryService.Event>();
    var verifiedQuestions = new HashSet<Long>();
    var evidence = new HashSet<Long>();
    for (var ref : refs) {
      switch (ref.type()) {
        case EVENT -> events.add(ref.id());
        case QUESTION -> questions.add(ref.id());
        case MESSAGE -> messages.add(ref.id());
        case CONVERSATION -> conversations.add(ref.id());
      }
    }
    for (ToolCall call : calls) {
      if (call.toolName() == ToolName.SUMMARIZE_CONVERSATION
          && call.status() == ToolCallStatus.FAILED) unsafeSummary = true;
      if (call.status() != ToolCallStatus.SUCCEEDED || call.resultData() == null
          || !(call.resultData().get("refs") instanceof List<?> resultRefs)) continue;
      if (call.resultData().get("data") instanceof Map<?, ?> data) {
        // Compare the evidence actually used with today's visible subset. Seeing the event
        // alone does not imply that all its original source conversations remain readable.
        Object event = data.get("event");
        if (event instanceof WorkbenchQueryService.Event e) {
          verifyEvidence(e.id(), e.evidenceMessageIds(), actor, wb, parents, evidence);
        } else if (event instanceof Map<?, ?> row && row.get("id") instanceof Number n
            && row.get("evidenceMessageIds") instanceof List<?> ids) {
          verifyEvidence(n.longValue(), ids, actor, wb, parents, evidence);
        }
        if (!call.readOnly()) {
          Object created = data.get(call.toolName() == ToolName.CREATE_QUESTION ? "question" : "task");
          if (created instanceof Map<?, ?> row && row.get("sourceMessageIds") instanceof List<?> sources) {
            for (Object source : sources) messages.add(((Number) source).longValue());
          }
        }
      }
      // A visible parent does not prove that its children are still readable. Recheck the
      // scoped page in bulk. Only rows displaced by pagination need individual checks.
      var page = new HashSet<Child>();
      if (call.toolName() == ToolName.QUERY_WORKBENCH && !resultRefs.isEmpty()
          && !"EVENT".equals(call.arguments().get("type"))) {
        var criteria = QueryWorkbenchTool.criteria(call.arguments());
        for (var item : wb.queryWorkbench(actor, criteria).items()) {
          page.add(new Child(item.type(), item.id(), item.eventId()));
        }
      }
      for (Object obj : resultRefs) {
        if (!(obj instanceof Map<?, ?> row) || !(row.get("id") instanceof Number n)) throw denied();
        long id = n.longValue();
        Long parent = row.get("eventId") instanceof Number p ? p.longValue() : null;
        if (parent != null) events.add(parent);
        switch (String.valueOf(row.get("type"))) {
          case "EVENT" -> events.add(id);
          case "QUESTION" -> {
            if (page.contains(new Child("QUESTION", id, parent))) verifiedQuestions.add(id);
            else if (parent == null) questions.add(id);
            else {
              if (parents.computeIfAbsent(parent, key -> wb.analyzeEvent(actor, key))
                  .questions().stream().noneMatch(q -> q.id() == id)) throw denied();
              verifiedQuestions.add(id);
            }
          }
          case "CONVERSATION" -> conversations.add(id);
          case "MESSAGE" -> messages.add(id);
          case "TASK" -> {
            if (parent == null) throw denied();
            if (!page.contains(new Child("TASK", id, parent))
                && parents.computeIfAbsent(parent, key -> wb.analyzeEvent(actor, key))
                    .tasks().stream().noneMatch(t -> t.id() == id)) throw denied();
          }
          default -> throw denied();
        }
      }
    }
    VisibleEvents.require(wb, actor, events);
    questions.forEach(id -> wb.requireQuestion(actor, id));
    questions.addAll(verifiedQuestions);
    conversations.forEach(id -> chat.requireReadable(actor, id));
    if (!messages.isEmpty()) {
      var visible = query.findVisible(actor, messages);
      if (!visible.keySet().containsAll(messages)) throw denied();
      for (var message : visible.values()) {
        conversations.add(message.conversationId());
        users.add(message.senderId());
      }
    }
    messages.addAll(evidence);
  }

  private record Child(String type, long id, Long eventId) {}

  private static void verifyEvidence(long id, List<?> previous, CurrentUser actor,
      WorkbenchQueryService wb, Map<Long, WorkbenchQueryService.Event> parents, Set<Long> evidence) {
    var current = parents.computeIfAbsent(id, key -> wb.analyzeEvent(actor, key));
    var visible = new HashSet<>(current.evidenceMessageIds());
    for (Object value : previous) {
      if (!(value instanceof Number n) || !visible.contains(n.longValue())) throw denied();
      evidence.add(n.longValue());
    }
  }

  private static BusinessException denied() {
    return new BusinessException(ErrorCode.FORBIDDEN, "引用不可访问");
  }

  void check(ToolName name, Map<String, Object> args) {
    if (!name.readOnly() && unsafeSummary) throw new ToolValidationException("摘要未完成，不能写入");
    if (args.get("context") != null) throw new ToolValidationException("请使用结构化引用");
    for (String key : List.of("messageIds", "sourceMessageIds")) {
      if (args.get(key) instanceof List<?> ids) {
        for (Object id : ids) {
          if (!messages.contains(((Number) id).longValue())) {
            throw new ToolValidationException(SummarizeConversationTool.INACCESSIBLE_MESSAGES);
          }
        }
      }
    }
    require(args, "eventId", events);
    require(args, "questionId", questions);
    require(args, "conversationId", conversations);
    require(args, "ownerId", users);
    require(args, "assigneeId", users);
  }

  private static void require(Map<String, Object> args, String key, Set<Long> known) {
    if (args.get(key) instanceof Number n && !known.contains(n.longValue())) {
      throw new ToolValidationException("引用不存在或无权使用，请选择对象，禁止猜测内部 ID");
    }
  }
}
