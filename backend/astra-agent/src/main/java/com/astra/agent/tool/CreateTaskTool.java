package com.astra.agent.tool;

import com.astra.common.error.BusinessException;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.UserDirectoryQuery;
import com.astra.workbench.api.TaskCommandService;
import com.astra.workbench.api.WorkbenchQueryService;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class CreateTaskTool implements ToolHandler {
  private static final Pattern DATE_PATTERN = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

  private final WorkbenchQueryService workbench;
  private final TaskCommandService tasks;
  private final MessageQuery messages;
  private final UserDirectoryQuery users;

  public CreateTaskTool(WorkbenchQueryService workbench, TaskCommandService tasks,
                        MessageQuery messages, UserDirectoryQuery users) {
    this.workbench = workbench;
    this.tasks = tasks;
    this.messages = messages;
    this.users = users;
  }

  @Override
  public ToolName name() {
    return ToolName.CREATE_TASK;
  }

  @Override
  public String description() {
    return "在指定事件下创建任务并指派负责人与期限（可空）；写入操作，必须经当前用户确认后执行。";
  }

  @Override
  public Map<String, Object> inputSchema() {
    Map<String, Object> properties = new LinkedHashMap<>();
    properties.put("eventId", ToolSchemas.integer(1, null, false));
    properties.put("text", ToolSchemas.string(1, 60, false));
    properties.put("ownerId", ToolSchemas.integer(1, null, true));
    properties.put("dueText", ToolSchemas.string(null, 20, true));
    properties.put("sourceMessageIds", ToolSchemas.arrayOf(
        ToolSchemas.integer(1, null, false), 0, 20));
    return ToolSchemas.object(properties,
        List.of("eventId", "text", "sourceMessageIds"));
  }

  @Override
  public void validate(CurrentUser actor, Map<String, Object> arguments) {
    Long eventId = ToolArgs.optLong(arguments, "eventId");
    if (eventId == null) {
      throw new ToolValidationException("缺少必填参数 eventId");
    }
    String due = ToolArgs.optString(arguments, "dueText");
    if (due != null) {
      if (!DATE_PATTERN.matcher(due).matches()) {
        throw new ToolValidationException("dueText 格式应为 yyyy-MM-dd");
      }
      try {
        LocalDate.parse(due);
      } catch (DateTimeParseException ex) {
        throw new ToolValidationException("dueText 不是有效日期");
      }
    }
    Long ownerId = ToolArgs.optLong(arguments, "ownerId");
    if (ownerId != null) {
      users.requireActiveBusinessUser(actor, ownerId);
    }
    List<Long> sourceIds = ToolArgs.optLongList(arguments, "sourceMessageIds");
    if (!sourceIds.isEmpty()) {
      Set<Long> unique = Set.copyOf(sourceIds);
      Map<Long, MessageQuery.Message> visible = messages.findVisible(actor, unique);
      if (visible == null || visible.size() != unique.size()) {
        throw new ToolValidationException("来源消息不存在或不可访问");
      }
    }
    workbench.analyzeEvent(actor, eventId);
  }

  @Override
  public ToolExecutionResult execute(ToolContext context, Map<String, Object> arguments) {
    validate(context.actor(), arguments);
    long eventId = ToolArgs.optLong(arguments, "eventId");
    String text = ToolArgs.optString(arguments, "text");
    Long ownerId = ToolArgs.optLong(arguments, "ownerId");
    String due = ToolArgs.optString(arguments, "dueText");
    List<Long> sourceIds = ToolArgs.optLongList(arguments, "sourceMessageIds");
    WorkbenchQueryService.Task created;
    try {
      created = tasks.create(context.actor(),
          new TaskCommandService.Create(eventId, text, ownerId, due == null ? "" : due, sourceIds));
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new ToolValidationException("创建任务失败");
    }
    List<ToolReference> refs = new ArrayList<>();
    refs.add(ToolReference.task(eventId, created.id(), created.code()));
    Map<String, Object> data = new LinkedHashMap<>();
    Map<String, Object> t = new LinkedHashMap<>();
    t.put("id", created.id());
    t.put("code", created.code());
    t.put("text", created.text());
    t.put("ownerId", created.ownerId());
    t.put("status", created.status());
    t.put("dueText", created.dueText());
    t.put("sourceMessageIds", created.sourceMessageIds());
    t.put("eventId", eventId);
    data.put("task", t);
    return ToolExecutionResult.ok("已创建任务 " + created.code(), data, refs);
  }

  @Override
  public String summarizeArguments(Map<String, Object> arguments) {
    Long eventId = ToolArgs.optLong(arguments, "eventId");
    Long ownerId = ToolArgs.optLong(arguments, "ownerId");
    String due = ToolArgs.optString(arguments, "dueText");
    List<Long> sourceIds = ToolArgs.optLongList(arguments, "sourceMessageIds");
    StringBuilder text = new StringBuilder();
    text.append("eventId=").append(eventId);
    text.append("，任务=").append(ToolArgs.truncate(ToolArgs.optString(arguments, "text"), 60));
    text.append("，负责人=").append(ownerId == null ? "待认领" : ownerId);
    text.append("，期限=").append(due == null ? "未设置" : due);
    text.append("，来源消息=").append(sourceIds);
    return text.toString();
  }
}
