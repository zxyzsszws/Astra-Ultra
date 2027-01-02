package com.astra.agent.tool;

import com.astra.agent.config.AgentProperties;
import com.astra.common.security.CurrentUser;
import com.astra.workbench.api.WorkbenchQueryService;
import com.astra.workbench.api.WorkbenchQueryService.Criteria;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** W1 owns filtering, visibility, counts and ordering. No inference from assistant text. */
@Component
public class QueryWorkbenchTool implements ToolHandler {
  private final WorkbenchQueryService workbench;
  private final AgentProperties properties;

  public QueryWorkbenchTool(WorkbenchQueryService workbench, AgentProperties properties) {
    this.workbench = workbench;
    this.properties = properties;
  }

  public ToolName name() { return ToolName.QUERY_WORKBENCH; }

  public String description() {
    return "分页查询有权访问的事件、问题或任务。按分类、快捷条件和关键词取交集；编号仅供展示。";
  }

  public Map<String, Object> inputSchema() {
    return ToolSchemas.object(Map.of(
        "type", Map.of("type", "string", "enum", List.of("EVENT", "QUESTION", "TASK")),
        "filter", Map.of("type", "string", "enum", List.of("mine", "other", "all")),
        "quickFilter", Map.of("type", "string", "enum", List.of("awaitingReply", "myTasks")),
        "q", ToolSchemas.string(0, 100, false),
        "page", ToolSchemas.integer(1, Integer.MAX_VALUE, false),
        "pageSize", ToolSchemas.integer(1, 100, false)), List.of("type"));
  }

  public void validate(CurrentUser actor, Map<String, Object> arguments) {
    ToolArgumentValidator.validate(inputSchema(), arguments);
  }

  public static Criteria criteria(Map<String, Object> args) {
    return new Criteria((String) args.get("type"), (String) args.getOrDefault("filter", "mine"),
        (String) args.get("quickFilter"), ToolArgs.optString(args, "q"),
        ((Number) args.getOrDefault("page", 1)).intValue(),
        ((Number) args.getOrDefault("pageSize", 20)).intValue());
  }

  public ToolExecutionResult execute(ToolContext context, Map<String, Object> args) {
    validate(context.actor(), args);
    var page = workbench.queryWorkbench(context.actor(), criteria(args));
    List<ToolReference> refs = page.items().stream()
        .map(f -> new ToolReference(f.eventId(), ToolRefType.valueOf(f.type()), f.id(), f.code()))
        .toList();
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("items", page.items());
    data.put("total", page.total());
    data.put("page", page.page());
    data.put("pageSize", page.pageSize());
    data.put("counts", page.counts());
    if (properties.isAnswerItemsEnabled() && "EVENT".equals(args.get("type"))) {
      // Pin the visible links at query time. A later attachment cannot become an answer source.
      var evidence = new LinkedHashMap<String, List<Long>>();
      var children = new LinkedHashMap<String, Map<String, List<Long>>>();
      for (var item : page.items()) {
        context.checkpoint().run();
        var event = workbench.analyzeEvent(context.actor(), item.id());
        var id = Long.toString(item.id());
        evidence.put(id, event.evidenceMessageIds());
        children.put(id, Map.of(
            "tasks", event.tasks().stream().map(WorkbenchQueryService.Task::id).toList(),
            "questions", event.questions().stream().map(WorkbenchQueryService.Question::id).toList()));
      }
      data.put("eventEvidence", evidence);
      data.put("eventChildren", children);
    }
    return ToolExecutionResult.ok("工作台匹配 " + page.total() + " 项", data, refs);
  }

  public String summarizeArguments(Map<String, Object> arguments) { return "查询工作台"; }
}
