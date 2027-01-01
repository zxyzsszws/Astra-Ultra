package com.astra.agent.tool;

import com.astra.common.security.CurrentUser;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** W1 owns filtering, visibility, counts and ordering. No inference from assistant text. */
@Component
public class QueryWorkbenchTool implements ToolHandler {
  public record Criteria(String type, String filter, String quickFilter, String q, int page, int pageSize) {}
  public record Fact(ToolRefType type, long id, String code, Long eventId, String title, String status) {}
  public record Page(List<Fact> items, long total) {}
  public interface Query {
    Page queryWorkbench(CurrentUser actor, Criteria criteria);
  }

  private final Optional<Query> port;

  public QueryWorkbenchTool(Optional<Query> port) {
    this.port = port;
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

  public ToolExecutionResult execute(ToolContext context, Map<String, Object> args) {
    validate(context.actor(), args);
    Criteria criteria = new Criteria((String) args.get("type"), (String) args.getOrDefault("filter", "mine"),
        (String) args.get("quickFilter"), ToolArgs.optString(args, "q"),
        ((Number) args.getOrDefault("page", 1)).intValue(),
        ((Number) args.getOrDefault("pageSize", 20)).intValue());
    Page page = port.orElseThrow(() -> new ToolValidationException("工作台查询暂不可用"))
        .queryWorkbench(context.actor(), criteria);
    List<ToolReference> refs = page.items().stream()
        .map(f -> new ToolReference(f.eventId(), f.type(), f.id(), f.code())).distinct().toList();
    return ToolExecutionResult.ok("工作台匹配 " + page.total() + " 项",
        Map.of("items", page.items(), "total", page.total(), "page", criteria.page(),
            "pageSize", criteria.pageSize()), refs);
  }

  public String summarizeArguments(Map<String, Object> arguments) { return "查询工作台"; }
}
