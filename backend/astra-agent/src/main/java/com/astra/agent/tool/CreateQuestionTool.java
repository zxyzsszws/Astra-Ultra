package com.astra.agent.tool;

import com.astra.common.error.BusinessException;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.UserDirectoryQuery;
import com.astra.workbench.api.QuestionCommandService;
import com.astra.workbench.api.WorkbenchQueryService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class CreateQuestionTool implements ToolHandler {
  private final WorkbenchQueryService workbench;
  private final QuestionCommandService questions;
  private final MessageQuery messages;
  private final UserDirectoryQuery users;

  public CreateQuestionTool(WorkbenchQueryService workbench, QuestionCommandService questions,
                            MessageQuery messages, UserDirectoryQuery users) {
    this.workbench = workbench;
    this.questions = questions;
    this.messages = messages;
    this.users = users;
  }

  @Override
  public ToolName name() {
    return ToolName.CREATE_QUESTION;
  }

  @Override
  public String description() {
    return "创建问题单并关联可选事件、处理人与来源消息；写入操作，必须经当前用户确认后执行。";
  }

  @Override
  public Map<String, Object> inputSchema() {
    Map<String, Object> properties = new LinkedHashMap<>();
    properties.put("eventId", ToolSchemas.integer(1, null, true));
    properties.put("title", ToolSchemas.string(1, 60, false));
    properties.put("questionText", ToolSchemas.string(1, 500, false));
    properties.put("assigneeId", ToolSchemas.integer(1, null, true));
    properties.put("sourceMessageIds", ToolSchemas.arrayOf(
        ToolSchemas.integer(1, null, false), 0, 20));
    return ToolSchemas.object(properties,
        List.of("title", "questionText", "sourceMessageIds"));
  }

  @Override
  public void validate(CurrentUser actor, Map<String, Object> arguments) {
    Long eventId = ToolArgs.optLong(arguments, "eventId");
    Long assigneeId = ToolArgs.optLong(arguments, "assigneeId");
    List<Long> sourceIds = ToolArgs.optLongList(arguments, "sourceMessageIds");
    if (eventId != null) {
      workbench.analyzeEvent(actor, eventId);
    }
    if (assigneeId != null) {
      users.requireActiveBusinessUser(actor, assigneeId);
    }
    requireVisibleMessages(actor, sourceIds);
  }

  private void requireVisibleMessages(CurrentUser actor, List<Long> sourceIds) {
    if (sourceIds.isEmpty()) {
      return;
    }
    Set<Long> unique = Set.copyOf(sourceIds);
    Map<Long, MessageQuery.Message> visible = messages.findVisible(actor, unique);
    if (visible == null || visible.size() != unique.size()) {
      throw new ToolValidationException("来源消息不存在或不可访问");
    }
  }

  @Override
  public ToolExecutionResult execute(ToolContext context, Map<String, Object> arguments) {
    validate(context.actor(), arguments);
    Long eventId = ToolArgs.optLong(arguments, "eventId");
    String title = ToolArgs.optString(arguments, "title");
    String questionText = ToolArgs.optString(arguments, "questionText");
    Long assigneeId = ToolArgs.optLong(arguments, "assigneeId");
    List<Long> sourceIds = ToolArgs.optLongList(arguments, "sourceMessageIds");
    WorkbenchQueryService.Question created;
    try {
      created = questions.create(context.actor(),
          new QuestionCommandService.Create(eventId, title, questionText, assigneeId, sourceIds));
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new ToolValidationException("创建问题单失败");
    }
    List<ToolReference> refs = new ArrayList<>();
    refs.add(ToolReference.of(ToolRefType.QUESTION, created.id(), created.code()));
    Map<String, Object> data = new LinkedHashMap<>();
    Map<String, Object> q = new LinkedHashMap<>();
    q.put("id", created.id());
    q.put("code", created.code());
    q.put("title", created.title());
    q.put("questionText", created.questionText());
    q.put("eventId", created.eventId());
    q.put("assigneeId", created.assigneeId());
    q.put("status", created.status());
    q.put("sourceMessageIds", created.sourceMessageIds());
    data.put("question", q);
    return ToolExecutionResult.ok("已创建问题单 " + created.code(), data, refs);
  }

  @Override
  public String summarizeArguments(Map<String, Object> arguments) {
    Long eventId = ToolArgs.optLong(arguments, "eventId");
    Long assigneeId = ToolArgs.optLong(arguments, "assigneeId");
    List<Long> sourceIds = ToolArgs.optLongList(arguments, "sourceMessageIds");
    StringBuilder text = new StringBuilder();
    text.append("eventId=").append(eventId == null ? "未关联" : eventId);
    text.append("，标题=").append(ToolArgs.truncate(ToolArgs.optString(arguments, "title"), 60));
    text.append("，处理人=").append(assigneeId == null ? "待认领" : assigneeId);
    text.append("，来源消息=").append(sourceIds);
    return text.toString();
  }
}
