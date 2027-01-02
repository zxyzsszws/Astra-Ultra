package com.astra.agent.runtime;

import static com.astra.agent.tool.ToolRefType.*;

import com.astra.agent.run.ToolCall;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.support.AgentTime;
import com.astra.agent.tool.ToolName;
import com.astra.agent.tool.ToolRefType;
import com.astra.agent.tool.ToolReference;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.UserDirectoryQuery;
import com.astra.workbench.api.WorkbenchQueryService;
import com.astra.workbench.api.WorkbenchQueryService.Event;
import com.astra.workbench.api.WorkbenchQueryService.EventOverview;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Intersect the original tool results with current domain permissions and attachment links. */
final class AnswerFacts {
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
  private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
  private final WorkbenchQueryService workbench;
  private final ConversationQuery conversations;
  private final MessageQuery messages;
  private final UserDirectoryQuery users;
  private final ObjectMapper json;

  AnswerFacts(WorkbenchQueryService workbench, ConversationQuery conversations, MessageQuery messages,
              UserDirectoryQuery users, ObjectMapper json) {
    this.workbench = workbench;
    this.conversations = conversations;
    this.messages = messages;
    this.users = users;
    this.json = json;
  }

  record Key(ToolRefType type, long id) {}
  record Source(ToolReference ref, String label) {
    Key key() { return new Key(ref.type(), ref.id()); }
  }
  record Item(ToolReference event, List<Source> sources) {}
  record Evidence(Source source, String fact) {}
  record Candidate(ToolReference event, String fact, Map<Key, String> ownActions, Map<Key, Evidence> evidence) {}
  record Scope(Map<Long, Set<Key>> links, Map<Long, String> states, String coverage) {}
  record Rechecked(List<Item> items, boolean lostAccess) {}

  /** A stored selection is an upper bound. Never derive missing items from candidate references. */
  Rechecked recheck(CurrentUser actor, Scope scope, List<Item> items) {
    // Check the chosen sources and the children that supplied the action text.
    var requested = new LinkedHashMap<Long, Set<Key>>();
    for (var item : items) {
      long id = item.event().id();
      var allowed = scope.links().getOrDefault(id, Set.of());
      for (var source : item.sources()) {
        if (allowed.contains(source.key())) {
          requested.computeIfAbsent(id, ignored -> new LinkedHashSet<>()).add(source.key());
        }
      }
      if (requested.containsKey(id)) {
        for (var key : allowed) {
          if (key.type() == TASK || key.type() == QUESTION) requested.get(id).add(key);
        }
      }
    }
    var current = load(actor, new Scope(requested, scope.states(), ""), requested.keySet(), true);
    var kept = new ArrayList<Item>();
    boolean lost = false;
    for (var item : items) {
      var event = current.remove(item.event().id());
      if (event == null || !event.event().equals(item.event())) continue;
      if (!event.evidence().keySet().containsAll(requested.get(item.event().id()))) lost = true;
      var sources = new LinkedHashMap<Key, Source>();
      for (var source : item.sources()) {
        var fact = event.evidence().get(source.key());
        if (fact != null && fact.source().ref().equals(source.ref())) {
          sources.putIfAbsent(source.key(), fact.source());
        }
      }
      if (sources.size() != item.sources().size()) lost = true;
      if (!sources.isEmpty()) kept.add(new Item(event.event(), List.copyOf(sources.values())));
    }
    return new Rechecked(kept, lost || kept.size() != items.size());
  }

  Scope scope(List<ToolCall> calls) {
    Map<Long, Set<Key>> links = new LinkedHashMap<>();
    Map<Long, String> states = new LinkedHashMap<>();
    String coverage = "";
    for (var call : calls) {
      if (call.toolName() != ToolName.QUERY_WORKBENCH && call.toolName() != ToolName.ANALYZE_EVENT) continue;
      if (call.status() != ToolCallStatus.SUCCEEDED || call.resultData() == null) {
        coverage = "部分查询未成功，只能依据已核对的结果。";
        continue;
      }
      var data = json.valueToTree(call.resultData().get("data"));
      if (call.toolName() == ToolName.QUERY_WORKBENCH) {
        for (var item : data.path("items")) {
          if ("EVENT".equals(item.path("type").asText())) {
            states.put(item.path("id").asLong(), clean(item.path("status").asText("")));
          }
        }
        int count = data.path("items").size();
        long total = data.path("total").asLong();
        int page = data.path("page").asInt();
        if (count < total || page > 1) {
          coverage = "仅有部分结果：共匹配 " + total + " 项，本次仅核对第 " + page + " 页的 " + count + " 项。";
        }
      }
      for (var node : json.valueToTree(call.resultData().get("refs"))) {
        ToolReference ref = json.convertValue(node, ToolReference.class);
        Long parent = ref.type() == EVENT ? Long.valueOf(ref.id()) : ref.eventId();
        if (parent == null) continue;
        var allowed = links.computeIfAbsent(parent, k -> new LinkedHashSet<>());
        allowed.add(new Key(ref.type(), ref.id()));
        if (ref.type() == EVENT) {
          var ids = call.toolName() == ToolName.ANALYZE_EVENT
              ? data.path("event").path("evidenceMessageIds")
              : data.path("eventEvidence").path(parent.toString());
          for (var id : ids) allowed.add(new Key(MESSAGE, id.asLong()));
          var children = data.path("eventChildren").path(parent.toString());
          for (var id : children.path("tasks")) allowed.add(new Key(TASK, id.asLong()));
          for (var id : children.path("questions")) allowed.add(new Key(QUESTION, id.asLong()));
        }
      }
    }
    return new Scope(links, states, coverage);
  }

  Map<Long, Candidate> load(CurrentUser actor, Scope scope, Set<Long> requested) {
    return load(actor, scope, requested, false);
  }

  private Map<Long, Candidate> load(CurrentUser actor, Scope scope, Set<Long> requested, boolean replay) {
    var ids = scope.links().keySet().stream().filter(requested::contains).toList();
    var overviews = VisibleEvents.available(workbench, actor, ids);
    var messageIds = new LinkedHashSet<Long>();
    for (Long id : ids) {
      for (Key key : scope.links().get(id)) if (key.type() == MESSAGE) messageIds.add(key.id());
    }
    var visible = messageIds.isEmpty() ? Map.<Long, MessageQuery.Message>of()
        : messages.findVisible(actor, messageIds);
    var names = new LinkedHashMap<Long, String>();
    var result = new LinkedHashMap<Long, Candidate>();
    for (long id : ids) {
      var overview = overviews.get(id);
      if (overview == null) continue;
      try {
        var keys = scope.links().get(id);
        if (replay && keys.equals(Set.of(new Key(EVENT, id)))) {
          var ref = ToolReference.of(EVENT, id, overview.code());
          var evidence = new LinkedHashMap<Key, Evidence>();
          add(evidence, ref, overview.title(), overview.title());
          result.put(id, new Candidate(ref, "", Map.of(), evidence));
          continue;
        }
        var detail = workbench.analyzeEvent(actor, id);
        if (detail.id() != id || !overview.code().equals(detail.code())) continue;
        var candidate = candidate(actor, overview, detail, keys, visible, names, scope.states().get(id), replay);
        if (!candidate.evidence().isEmpty()) result.put(id, candidate);
      } catch (BusinessException denied) {
        if (denied.code() != ErrorCode.NOT_FOUND && denied.code() != ErrorCode.FORBIDDEN) throw denied;
      }
    }
    return result;
  }

  private Candidate candidate(CurrentUser actor, EventOverview overview, Event detail, Set<Key> allowed,
      Map<Long, MessageQuery.Message> visible, Map<Long, String> names, String state, boolean replay) {
    var event = ToolReference.of(EVENT, detail.id(), detail.code());
    var evidence = new LinkedHashMap<Key, Evidence>();
    var actions = new ArrayList<String>();
    var own = new LinkedHashMap<Key, String>();
    boolean whole = allowed.contains(new Key(EVENT, detail.id()));
    var people = new LinkedHashSet<Long>();
    if (!replay) {
      for (var t : detail.tasks()) if (allowed.contains(new Key(TASK, t.id()))) people.add(t.ownerId());
      for (var q : detail.questions()) if (allowed.contains(new Key(QUESTION, q.id()))) people.add(q.assigneeId());
      people.remove(null);
      people.remove(actor.userId());
    }
    var directory = people.isEmpty() ? Map.<Long, UserDirectoryQuery.User>of() : users.findUsers(actor, people);
    if (whole) add(evidence, event, overview.title(), overview.title());
    for (var task : detail.tasks()) {
      var key = new Key(TASK, task.id());
      if (!allowed.contains(key)) continue;
      boolean self = Long.valueOf(actor.userId()).equals(task.ownerId());
      boolean done = "COMPLETED".equals(task.status());
      String fact = task.text() + "，" + (task.ownerId() == null ? "未指派"
          : self ? "本人负责" : person(directory, task.ownerId()) + "负责")
          + (done ? "，已完成" : "，未完成")
          + (task.dueText() == null || task.dueText().isBlank() ? "，期限未定" : "，截止 " + task.dueText());
      actions.add(fact);
      if (self && !done) own.put(key, fact);
      add(evidence, ToolReference.task(detail.id(), task.id(), task.code()), task.text(), fact);
    }
    for (var q : detail.questions()) {
      var key = new Key(QUESTION, q.id());
      if (!allowed.contains(key)) continue;
      boolean pending = List.of("OPEN", "REOPENED", "PARTIAL").contains(q.status());
      boolean self = Long.valueOf(actor.userId()).equals(q.assigneeId());
      String fact = q.title() + (pending ? self ? "，待本人回复" : "，待" + person(directory, q.assigneeId())
          + "回复" : "，无需本人回复");
      actions.add(fact);
      if (self && pending) own.put(key, fact);
      add(evidence, new ToolReference(detail.id(), QUESTION, q.id(), q.code()), q.title(), fact);
    }
    for (long id : detail.evidenceMessageIds()) {
      var message = visible.get(id);
      if (message == null || !allowed.contains(new Key(MESSAGE, id))) continue;
      String name = names.computeIfAbsent(message.conversationId(),
          conversation -> conversations.requireReadable(actor, conversation).name());
      String label = (clean(name).isBlank() ? "" : clean(name) + " · ") + message.senderName() + " · "
          + TIME.format(message.sentAt().atZoneSameInstant(AgentTime.ZONE));
      add(evidence, ToolReference.of(MESSAGE, id, message.code()), label,
          DATE_TIME.format(message.sentAt().atZoneSameInstant(AgentTime.ZONE))
              + " " + message.senderName() + "：" + message.content());
    }
    String fact = overview.title() + (whole ? "；进展：" + clean(overview.progressSummary())
        + "；下一步：" + clean(overview.nextStep()) + "；负责人：" + clean(overview.ownerName()) : "")
        + "；" + String.join("；", actions);
    if (state != null && !state.isBlank()) fact += "；状态：" + state;
    if (overview.updatedAt() != null) fact += "；更新于 " + overview.updatedAt().atZoneSameInstant(AgentTime.ZONE).toLocalDateTime();
    return new Candidate(event, fact, own, evidence);
  }

  private static String person(Map<Long, UserDirectoryQuery.User> directory, Long id) {
    var user = id == null ? null : directory.get(id);
    return user == null ? "他人" : clean(user.name());
  }

  private static void add(Map<Key, Evidence> result, ToolReference ref, String label, String fact) {
    var text = clean(label);
    if (text.isBlank()) return;
    var source = new Source(ref, text);
    result.putIfAbsent(source.key(), new Evidence(source, fact));
  }

  private static String clean(String text) {
    return text == null ? "" : text.replaceAll("<[^>]*>", "").replaceAll("[<>\\p{Cc}\\p{Cf}]", " ").strip();
  }
}
