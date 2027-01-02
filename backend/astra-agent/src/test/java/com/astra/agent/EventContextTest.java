package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.runtime.LlmMessage;
import com.astra.agent.session.AgentContextRef;
import com.astra.agent.session.AgentContextRefType;
import com.astra.agent.session.AgentRunStatus;
import com.astra.common.error.BusinessException;
import com.astra.workbench.api.WorkbenchQueryService.Event;
import com.astra.workbench.api.WorkbenchQueryService.Question;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class EventContextTest {
  private final AgentTestHarness h = new AgentTestHarness();
  private final AgentContextRef event = new AgentContextRef(AgentContextRefType.EVENT, 38);

  private void seed(String progress) {
    var task = h.workbench.events.get(2L).tasks().get(0);
    var question = new Question(20, "Q-101", "是否保修", "保修期限", 38L,
        AgentTestHarness.USER_MAIN, "OPEN", List.of(803L));
    h.workbench.questions.put(20L, question);
    h.workbench.events.put(38L, new Event(38, "XM-1143", "维修", progress,
        "准备备件", List.of(question), List.of(task), List.of(803L, 804L)));
  }

  @Test
  void stubDerivesToolArgumentFromVisiblePromptAndAnswersFromActualResult() {
    seed("已排查");
    h.llm.onRequest = request -> {
      if (h.llm.callCount() == 1) {
        String prompt = request.messages().get(0).content();
        assertThat(prompt).contains("XM-1143", "业务编号");
        var match = Pattern.compile("eventId=(\\d+)").matcher(prompt);
        assertThat(match.find()).isTrue();
        assertThat(match.group(1)).isEqualTo("38");
        h.llm.enqueueToolCall("analysis", "analyze_event", "{\"eventId\":" + match.group(1) + "}");
      } else {
        var result = request.messages().get(request.messages().size() - 1);
        assertThat(result.role()).isEqualTo(LlmMessage.Role.TOOL);
        assertThat(result.content()).contains("XM-1143", "已排查", "准备备件", "是否保修",
            "联系厂家确认保修", "803", "804").doesNotContain("其他组内部消息");
        h.llm.enqueueText("XM-1143 已排查，待确认保修并准备备件。");
      }
    };
    long id = h.startRun(h.newSession().id(), "@this 请分析", List.of(event), null).runId();
    assertThat(h.run(id).status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(h.run(id).stepCount()).isEqualTo(2);
    assertThat(h.toolCalls.findByRunId(id)).singleElement().satisfies(call -> {
      assertThat(call.arguments()).containsEntry("eventId", 38);
      assertThat(call.status()).isEqualTo(ToolCallStatus.SUCCEEDED);
    });
  }

  @Test
  void idsSurviveLongTextAndLaterRefsStillRequireAccess() {
    seed("进展".repeat(3000));
    var refs = List.of(event, new AgentContextRef(AgentContextRefType.QUESTION, 20),
        new AgentContextRef(AgentContextRefType.CONVERSATION, 4),
        new AgentContextRef(AgentContextRefType.MESSAGE, 803));
    assertThat(h.promptBuilder.resolveContext(h.core.requireCurrent(), refs))
        .hasSizeLessThanOrEqualTo(4000).contains("eventId=38", "questionId=20",
            "conversationId=4", "messageId=803", "XM-1143", "截断");
    for (var bad : List.of(new AgentContextRef(AgentContextRefType.EVENT, 1143),
        new AgentContextRef(AgentContextRefType.QUESTION, 999),
        new AgentContextRef(AgentContextRefType.CONVERSATION, 5),
        new AgentContextRef(AgentContextRefType.MESSAGE, 900),
        new AgentContextRef(AgentContextRefType.MESSAGE, 999))) {
      assertThatThrownBy(() -> h.newSession("不可见", List.of(event, bad)))
          .isInstanceOf(BusinessException.class).hasMessage("上下文引用不可访问");
    }
    assertThat(h.llm.callCount()).isZero();
  }

  @Test
  void analysisRequiresAtLeastOneValidInternalId() {
    for (String args : List.of("{}", "{\"eventId\":0}", "{\"questionId\":-1}",
        "{\"eventId\":\"XM-1143\"}", "{\"eventId\":1143}", "{\"questionId\":999}")) {
      h.llm.enqueueToolCall("bad", "analyze_event", args);
      h.llm.enqueueText("无法分析");
      long id = h.startRun(h.newSession().id(), "分析").runId();
      var call = h.toolCalls.findByRunId(id).get(0);
      assertThat(call.status()).isEqualTo(ToolCallStatus.FAILED);
      assertThat(call.resultData()).isNull();
      assertThat(call.errorMessage()).isNotBlank().doesNotContain("XM-1143", "999");
      if ("{}".equals(args)) {
        assertThat(call.errorMessage()).isEqualTo("必须提供 eventId 或 questionId");
      }
    }
    h.llm.enqueueToolCall("q", "analyze_event", "{\"questionId\":20}");
    h.llm.enqueueText("已读取问题");
    long id = h.startRun(h.newSession().id(), "问题",
        List.of(new AgentContextRef(AgentContextRefType.QUESTION, 20)), null).runId();
    assertThat(h.toolCalls.findByRunId(id).get(0).status()).isEqualTo(ToolCallStatus.SUCCEEDED);
  }
}
