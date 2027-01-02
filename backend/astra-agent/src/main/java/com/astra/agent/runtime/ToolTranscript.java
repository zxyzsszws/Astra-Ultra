package com.astra.agent.runtime;

import com.astra.agent.run.ToolCall;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.support.AgentJson;
import com.astra.agent.tool.ToolName;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashMap;
import java.util.Map;

/** Budget the serialized model view, leaving the persisted tool result and SSE references intact. */
final class ToolTranscript {
  private static final int MAX_CHARS = 4000;

  private ToolTranscript() {}

  static String encode(ObjectMapper json, ToolCall call) {
    ObjectNode root = json.createObjectNode();
    root.put("status", call.status().name());
    String summary = switch (call.status()) {
      case SUCCEEDED -> call.resultSummary();
      case FAILED -> "工具执行失败：" + call.resultSummary();
      case REJECTED, CANCELLED -> "工具未执行：" + (call.resultSummary().isBlank()
          ? "用户取消或审批已失效" : call.resultSummary());
      default -> "工具尚未执行";
    };
    root.put("summary", summary);
    if (call.status() == ToolCallStatus.SUCCEEDED && call.resultData() != null) {
      root.set("data", json.valueToTree(call.resultData().get("data")));
      if (root.get("data") instanceof ObjectNode data) {
        data.remove("eventEvidence");
        data.remove("eventChildren");
      }
      root.set("refs", json.valueToTree(call.resultData().get("refs")));
      if (call.toolName() == ToolName.SUMMARIZE_CONVERSATION
          && root.path("data").has("readMessageIds")) {
        return summary(json, root);
      }
    }
    String full = AgentJson.write(json, root);
    if (full.length() <= MAX_CHARS) {
      return full;
    }
    if (root.path("data").isObject() && root.path("refs").isArray()) {
      if (call.toolName() == ToolName.QUERY_WORKBENCH) {
        var result = partialResult(json, root);
        var data = result.putObject("data");
        for (String key : java.util.List.of("page", "pageSize", "total", "counts")) {
          data.set(key, root.path("data").path(key));
        }
        var items = data.putArray("items");
        var refs = result.putArray("refs");
        for (JsonNode item : root.path("data").path("items")) {
          var ref = root.path("refs").path(items.size());
          if (ref.isMissingNode()) break;
          int size = items.size();
          appendIfFits(json, result, items, item, refs, ref);
          if (items.size() == size) break;
        }
        return AgentJson.write(json, result);
      }
      if (call.toolName() == ToolName.ANALYZE_EVENT) {
        return eventAnalysis(json, root);
      }
      if (call.toolName() == ToolName.DRAFT_REPLY) {
        return draftReply(json, root);
      }
    }
    root.remove("data");
    root.remove("refs");
    root.put("coverage", "PARTIAL");
    String brief = AgentJson.write(json, root);
    if (brief.length() > MAX_CHARS) {
      root.put("summary", "工具结果超出预算，未提供详情");
      brief = AgentJson.write(json, root);
    }
    return brief;
  }

  private static String eventAnalysis(ObjectMapper json, ObjectNode original) {
    ObjectNode result = partialResult(json, original);
    ObjectNode data = result.putObject("data");
    ArrayNode refs = result.putArray("refs");
    Map<ReferenceKey, JsonNode> index = indexRefs(original.path("refs"));

    JsonNode originalEvent = original.at("/data/event");
    if (originalEvent.isObject()) {
      ObjectNode event = copyIdentity(json, data, "event", originalEvent);
      copyPreview(json, event, originalEvent, "title", 240);
      copyPreview(json, event, originalEvent, "progressSummary", 650);
      copyPreview(json, event, originalEvent, "nextStep", 650);
    }
    JsonNode originalQuestion = original.at("/data/question");
    if (originalQuestion.isObject()) {
      ObjectNode question = copyIdentity(json, data, "question", originalQuestion);
      question.set("eventId", originalQuestion.get("eventId"));
      copyPreview(json, question, originalQuestion, "title", 240);
      copyPreview(json, question, originalQuestion, "status", 80);
      copyPreview(json, question, originalQuestion, "questionText", 500);
    }
    if (data.get("event") instanceof ObjectNode event) {
      JsonNode originalQuestions = originalEvent.path("questions");
      JsonNode originalTasks = originalEvent.path("tasks");
      JsonNode originalEvidence = originalEvent.path("evidenceMessageIds");
      event.put("questionCount", originalQuestions.size());
      event.put("taskCount", originalTasks.size());
      event.put("evidenceCount", originalEvidence.size());
      ArrayNode questions = event.putArray("questions");
      ArrayNode tasks = event.putArray("tasks");
      ArrayNode evidence = event.putArray("evidenceMessageIds");
      appendIfFits(json, result, null, null, refs, index.get(key("EVENT", originalEvent)));
      if (originalQuestion.isObject()) {
        appendIfFits(json, result, null, null, refs, index.get(key("QUESTION", originalQuestion)));
      }
      int rows = Math.max(originalQuestions.size(),
          Math.max(originalTasks.size(), originalEvidence.size()));
      // Give each category a chance to fit before adding more rows from the same one.
      for (int i = 0; i < rows; i++) {
        if (i < originalEvidence.size()) {
          appendIfFits(json, result, evidence, originalEvidence.get(i), refs, null);
        }
        addReferencedRow(json, result, questions, originalQuestions.get(i), refs, index, "QUESTION");
        addReferencedRow(json, result, tasks, originalTasks.get(i), refs, index, "TASK");
      }
    } else if (originalQuestion.isObject()) {
      appendIfFits(json, result, null, null, refs, index.get(key("QUESTION", originalQuestion)));
    }
    return AgentJson.write(json, result);
  }

  private static String draftReply(ObjectMapper json, ObjectNode original) {
    ObjectNode result = partialResult(json, original);
    ObjectNode data = result.putObject("data");
    ArrayNode refs = result.putArray("refs");
    Map<ReferenceKey, JsonNode> index = indexRefs(original.path("refs"));
    JsonNode originalData = original.path("data");
    String context = originalData.hasNonNull("event") ? "event" : "conversation";
    JsonNode source = originalData.path(context);
    if (source.isObject()) {
      copyIdentity(json, data, context, source);
    }
    ArrayNode citations = data.putArray("citations");
    data.set("sent", originalData.get("sent"));
    String draft = originalData.path("draft").asText();
    data.put("draft", "");
    int available = MAX_CHARS - AgentJson.write(json, result).length() + 2;
    if (available >= AgentJson.write(json, draft).length()) {
      data.put("draft", draft);
    } else {
      data.put("draftTruncated", true);
      // Leave room for visible citation rows when a draft needs an excerpt.
      int excerptBudget = MAX_CHARS - AgentJson.write(json, result).length() + 2 - 650;
      data.put("draft", fittingPrefix(json, draft, excerptBudget));
    }
    if (source.isObject()) {
      String type = "event".equals(context) ? "EVENT" : "CONVERSATION";
      appendIfFits(json, result, null, null, refs, index.get(key(type, source)));
    }
    for (JsonNode citation : originalData.path("citations")) {
      addReferencedRow(json, result, citations, citation, refs, index, "MESSAGE");
    }
    return AgentJson.write(json, result);
  }

  private static ObjectNode partialResult(ObjectMapper json, ObjectNode original) {
    return json.createObjectNode().put("status", original.path("status").asText())
        .put("coverage", "PARTIAL");
  }

  private static ObjectNode copyIdentity(ObjectMapper json, ObjectNode target, String field,
                                         JsonNode source) {
    ObjectNode identity = target.putObject(field);
    identity.set("id", source.get("id"));
    copyPreview(json, identity, source, "code", 120);
    return identity;
  }

  private static void copyPreview(ObjectMapper json, ObjectNode target, JsonNode source,
                                  String field, int budget) {
    JsonNode value = source.get(field);
    if (value == null) {
      return;
    }
    if (!value.isTextual() || AgentJson.write(json, value).length() <= budget) {
      target.set(field, value);
    } else {
      int markerLength = AgentJson.write(json, "…").length() - 2;
      target.put(field, fittingPrefix(json, value.asText(), budget - markerLength) + "…");
    }
  }

  private static String fittingPrefix(ObjectMapper json, String text, int budget) {
    int left = 0;
    int right = Math.min(text.length(), Math.max(0, budget));
    while (left < right) {
      int middle = (left + right + 1) / 2;
      if (AgentJson.write(json, prefix(text, middle)).length() <= budget) {
        left = middle;
      } else {
        right = middle - 1;
      }
    }
    return prefix(text, left);
  }

  private static String prefix(String text, int end) {
    if (end > 0 && end < text.length() && Character.isSurrogatePair(
        text.charAt(end - 1), text.charAt(end))) {
      end--;
    }
    return text.substring(0, end);
  }

  private static Map<ReferenceKey, JsonNode> indexRefs(JsonNode refs) {
    Map<ReferenceKey, JsonNode> index = new HashMap<>();
    for (JsonNode ref : refs) {
      index.put(key(ref.path("type").asText(), ref), ref);
    }
    return index;
  }

  private static ReferenceKey key(String type, JsonNode node) {
    return new ReferenceKey(type, node.path("id").asLong());
  }

  private static void addReferencedRow(ObjectMapper json, ObjectNode result, ArrayNode rows,
                                       JsonNode row, ArrayNode refs,
                                       Map<ReferenceKey, JsonNode> index, String type) {
    if (row != null) {
      JsonNode ref = index.get(key(type, row));
      if (ref != null) {
        appendIfFits(json, result, rows, row, refs, ref);
      }
    }
  }

  private static void appendIfFits(ObjectMapper json, ObjectNode result, ArrayNode rows,
                                   JsonNode row, ArrayNode refs, JsonNode ref) {
    boolean addRef = ref != null && !containsReference(refs, ref);
    if (rows != null) {
      rows.add(row);
    }
    if (addRef) {
      refs.add(ref);
    }
    // A row and its reference either both fit or are both left out.
    if (AgentJson.write(json, result).length() > MAX_CHARS) {
      if (rows != null) {
        rows.remove(rows.size() - 1);
      }
      if (addRef) {
        refs.remove(refs.size() - 1);
      }
    }
  }

  private static boolean containsReference(ArrayNode refs, JsonNode candidate) {
    for (JsonNode ref : refs) {
      if (ref.equals(candidate)) {
        return true;
      }
    }
    return false;
  }

  private record ReferenceKey(String type, long id) {}

  private static String summary(ObjectMapper json, ObjectNode root) {
    ObjectNode data = (ObjectNode) root.get("data");
    ArrayNode messages = (ArrayNode) data.get("messages");
    ArrayNode refs = (ArrayNode) root.get("refs");
    data.put("shownCount", messages.size());
    String full = AgentJson.write(json, root);
    if (full.length() <= MAX_CHARS) {
      return full;
    }

    data.put("coverage", "PARTIAL");
    data.put("incomplete", true);
    ArrayNode shown = data.putArray("messages");
    ArrayNode citations = root.putArray("refs");
    citations.add(refs.get(0)); // conversation, then one citation per message in the same order
    data.put("shownCount", 0);
    // Drop display-only metadata before sacrificing content. Up to 100 long IDs fit intact.
    root.remove("summary");
    ((ObjectNode) data.get("conversation")).remove("name");
    String best = AgentJson.write(json, root);
    for (int i = messages.size() - 1; i >= 0; i--) {
      ObjectNode item = (ObjectNode) messages.get(i);
      shown.insert(0, item);
      citations.insert(1, refs.get(i + 1));
      data.put("shownCount", shown.size());
      String candidate = AgentJson.write(json, root);
      if (candidate.length() > MAX_CHARS && shown.size() == 1) {
        // Highly escaped text can overflow even for a single row. Shorten just its content.
        String content = item.path("content").asText();
        while (candidate.length() > MAX_CHARS && !content.isEmpty()) {
          int end = content.length() / 2;
          if (end > 0 && Character.isHighSurrogate(content.charAt(end - 1))) {
            end--;
          }
          content = content.substring(0, end);
          item.put("content", content);
          item.put("contentTruncated", true);
          candidate = AgentJson.write(json, root);
        }
      }
      if (candidate.length() > MAX_CHARS) {
        break;
      }
      best = candidate;
    }
    return best;
  }
}
