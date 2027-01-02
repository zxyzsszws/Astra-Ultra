package com.astra.agent.runtime;

import com.astra.agent.run.AgentTraceEvent;
import com.astra.agent.run.AgentTraceType;
import com.astra.agent.run.ToolCall;
import com.astra.agent.runtime.AnswerFacts.Item;
import com.astra.common.security.CurrentUser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;

/** One read-time view for the REST history, replay and the live stream. Nothing is written back. */
record AnswerProjection(boolean redact, List<Item> items) {
  static final String HIDDEN = "部分引用已不可访问，原回答已隐藏。";
  static final AnswerProjection ORIGINAL = new AnswerProjection(false, null);

  static AnswerProjection review(ObjectMapper json, AnswerFacts facts, CurrentUser actor,
                                 List<ToolCall> calls, AgentTraceEvent end, boolean lostAccess) {
    if (!"SUCCEEDED".equals(end.payload().get("status"))) return new AnswerProjection(true, null);
    List<Item> original;
    try {
      original = json.convertValue(end.payload().get("answerItems"), new TypeReference<List<Item>>() {});
      if (original == null || original.stream().anyMatch(i -> i == null || i.event() == null
          || i.sources() == null || i.sources().isEmpty() || i.sources().stream()
              .anyMatch(s -> s == null || s.ref() == null || s.label() == null || s.label().isBlank()))) {
        return new AnswerProjection(true, null);
      }
    } catch (IllegalArgumentException malformed) {
      return new AnswerProjection(true, null);
    }
    var checked = facts.recheck(actor, facts.scope(calls), original);
    // Names can change without a permission change. Only removed identities affect the text.
    boolean redact = lostAccess || checked.lostAccess();
    var kept = checked.items();
    return new AnswerProjection(redact, redact && kept.isEmpty() ? null : kept);
  }

  AgentTraceEvent apply(AgentTraceEvent event) {
    if (!redact && event.type() != AgentTraceType.RUN_FINISHED) return event;
    var data = new LinkedHashMap<>(event.payload());
    switch (event.type()) {
      case RUN_FINISHED -> {
        data.remove("answerItems");
        if (items != null) data.put("answerItems", items);
      }
      case TEXT_DELTA -> data.put("delta", "");
      case TEXT -> data.put("text", HIDDEN);
      case TOOL_CALL -> data.put("argumentsSummary", HIDDEN);
      case TOOL_RESULT -> {
        data.remove("refs");
        data.remove("coverage");
        data.put("resultSummary", HIDDEN);
      }
      case STATUS -> {
        data.remove("progress");
        data.put("message", HIDDEN);
      }
      default -> { return event; }
    }
    return new AgentTraceEvent(event.runId(), event.seq(), event.type(), data, event.createdAt());
  }
}
