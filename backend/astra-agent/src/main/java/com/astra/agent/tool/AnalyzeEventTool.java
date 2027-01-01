package com.astra.agent.tool;

import com.astra.common.security.CurrentUser;
import com.astra.workbench.api.WorkbenchQueryService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class AnalyzeEventTool implements ToolHandler {
  private final WorkbenchQueryService workbench;

  public AnalyzeEventTool(WorkbenchQueryService workbench) {
    this.workbench = workbench;
  }

  @Override
  public ToolName name() {
    return ToolName.ANALYZE_EVENT;
  }

  @Override
  public String description() {
    return "读取当前用户可见的事件详情、进展、问题、任务与证据消息内部 ID。"
        + "至少提供 eventId 或 questionId 一项，使用可见上下文中的内部数字 ID，禁止从业务编号推算。";
  }

  @Override
  public Map<String, Object> inputSchema() {
    Map<String, Object> properties = new LinkedHashMap<>();
    var eventId = ToolSchemas.integer(1, null, true);
    eventId.put("description", "事件内部数字 ID，与 questionId 至少填一项");
    var questionId = ToolSchemas.integer(1, null, true);
    questionId.put("description", "问题内部数字 ID，与 eventId 至少填一项");
    properties.put("eventId", eventId);
    properties.put("questionId", questionId);
    properties.put("focus", ToolSchemas.string(null, 200, true));
    return ToolSchemas.object(properties, List.of());
  }

  @Override
  public void validate(CurrentUser actor, Map<String, Object> arguments) {
    Long eventId = ToolArgs.optLong(arguments, "eventId");
    Long questionId = ToolArgs.optLong(arguments, "questionId");
    if (eventId == null && questionId == null) {
      throw new ToolValidationException("必须提供 eventId 或 questionId");
    }
  }

  @Override
  public ToolExecutionResult execute(ToolContext context, Map<String, Object> arguments) {
    Long eventId = ToolArgs.optLong(arguments, "eventId");
    Long questionId = ToolArgs.optLong(arguments, "questionId");
    String focus = ToolArgs.optString(arguments, "focus");
    Map<String, Object> data = new LinkedHashMap<>();
    List<ToolReference> refs = new ArrayList<>();
    StringBuilder summary = new StringBuilder();
    if (eventId != null) {
      WorkbenchQueryService.Event event = workbench.analyzeEvent(context.actor(), eventId);
      data.put("event", event);
      if (focus != null) {
        data.put("focus", ToolArgs.truncate(focus, 200));
      }
      refs.add(ToolReference.of(ToolRefType.EVENT, event.id(), event.code()));
      for (WorkbenchQueryService.Question q : event.questions()) {
        refs.add(ToolReference.of(ToolRefType.QUESTION, q.id(), q.code()));
      }
      for (WorkbenchQueryService.Task t : event.tasks()) {
        refs.add(ToolReference.task(event.id(), t.id(), t.code()));
      }
      summary.append("已分析事件 ").append(event.code())
          .append("：问题 ").append(event.questions().size())
          .append(" 个，任务 ").append(event.tasks().size())
          .append(" 个，证据 ").append(event.evidenceMessageIds().size()).append(" 条");
    }
    if (questionId != null) {
      WorkbenchQueryService.Question question = workbench.requireQuestion(context.actor(), questionId);
      data.put("question", question);
      refs.add(ToolReference.of(ToolRefType.QUESTION, question.id(), question.code()));
      if (!summary.isEmpty()) {
        summary.append("；");
      }
      summary.append("已读取问题 ").append(question.code()).append("（").append(question.title()).append("）");
    }
    return ToolExecutionResult.ok(ToolArgs.truncate(summary.toString(), 900), data, refs);
  }

  @Override
  public String summarizeArguments(Map<String, Object> arguments) {
    Long eventId = ToolArgs.optLong(arguments, "eventId");
    Long questionId = ToolArgs.optLong(arguments, "questionId");
    String focus = ToolArgs.optString(arguments, "focus");
    StringBuilder text = new StringBuilder();
    if (eventId != null) {
      text.append("eventId=").append(eventId);
    }
    if (questionId != null) {
      if (!text.isEmpty()) text.append("，");
      text.append("questionId=").append(questionId);
    }
    if (focus != null) {
      if (!text.isEmpty()) text.append("，");
      text.append("focus=").append(ToolArgs.truncate(focus, 60));
    }
    return text.toString();
  }
}
