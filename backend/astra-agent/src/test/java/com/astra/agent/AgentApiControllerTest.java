package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.agent.approval.ApprovalDecision;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.session.AgentContextRef;
import com.astra.agent.session.AgentContextRefType;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.view.AgentViews;
import com.astra.agent.web.AgentAdminController;
import com.astra.agent.web.AgentController;
import com.astra.agent.web.AgentRequests;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/** Controller mapping/request-response checks against docs/openapi.yaml endpoint shapes. */
class AgentApiControllerTest {
  private static MockHttpServletRequest request(String requestId) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    if (requestId != null) {
      request.setAttribute("requestId", requestId);
    }
    return request;
  }

  @Test
  void controllerRouteMappingsMatchOpenApiPaths() throws Exception {
    assertThat(AgentController.class.getAnnotation(RequestMapping.class).value())
        .containsExactly("/api/agent");
    assertThat(AgentAdminController.class.getAnnotation(RequestMapping.class).value())
        .containsExactly("/api/admin");

    assertGet(AgentController.class, "listSessions", "/sessions");
    assertPost(AgentController.class, "createSession", "/sessions");
    assertGet(AgentController.class, "getSession", "/sessions/{sessionId}");
    assertDelete(AgentController.class, "deleteSession", "/sessions/{sessionId}");
    assertPost(AgentController.class, "createRun", "/sessions/{sessionId}/runs");
    assertGet(AgentController.class, "getRun", "/runs/{runId}");
    assertGet(AgentController.class, "streamRun", "/runs/{runId}/stream");
    assertPost(AgentController.class, "cancelRun", "/runs/{runId}/cancel");
    assertPost(AgentController.class, "confirmApproval", "/approvals/{approvalId}/confirm");
    assertGet(AgentController.class, "active", "/runs/active");
    assertGet(AgentController.class, "pendingApproval", "/approvals/{approvalId}");
    assertPost(AgentController.class, "rejectApproval", "/approvals/{approvalId}/reject");

    assertGet(AgentAdminController.class, "listSkills", "/skills");
    assertPost(AgentAdminController.class, "createSkill", "/skills");
    assertPut(AgentAdminController.class, "updateSkill", "/skills/{skillId}");
    assertPatch(AgentAdminController.class, "toggleSkill", "/skills/{skillId}/enabled");
    assertGet(AgentAdminController.class, "getModelConfig", "/model-config");
    assertPut(AgentAdminController.class, "updateModelConfig", "/model-config");
    assertPost(AgentAdminController.class, "testModelConfig", "/model-config/test");
  }

  private static java.lang.reflect.Method anyMethod(Class<?> type, String name) {
    return java.util.Arrays.stream(type.getDeclaredMethods())
        .filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
  }

  private static void assertGet(Class<?> type, String name, String path) {
    GetMapping mapping = anyMethod(type, name).getAnnotation(GetMapping.class);
    assertThat(mapping).as("@GetMapping on %s", name).isNotNull();
    assertThat(mapping.value()).containsExactly(path);
  }

  private static void assertPost(Class<?> type, String name, String path) {
    PostMapping mapping = anyMethod(type, name).getAnnotation(PostMapping.class);
    assertThat(mapping).as("@PostMapping on %s", name).isNotNull();
    assertThat(mapping.value()).containsExactly(path);
  }

  private static void assertPut(Class<?> type, String name, String path) {
    PutMapping mapping = anyMethod(type, name).getAnnotation(PutMapping.class);
    assertThat(mapping).as("@PutMapping on %s", name).isNotNull();
    assertThat(mapping.value()).containsExactly(path);
  }

  private static void assertPatch(Class<?> type, String name, String path) {
    PatchMapping mapping = anyMethod(type, name).getAnnotation(PatchMapping.class);
    assertThat(mapping).as("@PatchMapping on %s", name).isNotNull();
    assertThat(mapping.value()).containsExactly(path);
  }

  private static void assertDelete(Class<?> type, String name, String path) {
    DeleteMapping mapping = anyMethod(type, name).getAnnotation(DeleteMapping.class);
    assertThat(mapping).as("@DeleteMapping on %s", name).isNotNull();
    assertThat(mapping.value()).containsExactly(path);
  }

  @Test
  void sessionRunAndStreamEndpointsWorkThroughControllerShapes() throws Exception {
    AgentTestHarness h = new AgentTestHarness();
    MockHttpServletRequest req = request("req_ctrl_1");

    var createdSession = h.controller.createSession(
        new AgentRequests.CreateAgentSessionRequest(" 控制器会话 ",
            List.of(new AgentContextRef(AgentContextRefType.EVENT, AgentTestHarness.EVENT_ID))), req);
    assertThat(createdSession.code()).isEqualTo("OK");
    assertThat(createdSession.requestId()).isEqualTo("req_ctrl_1");
    long sessionId = createdSession.data().id();
    assertThat(createdSession.data().title()).isEqualTo("控制器会话");

    var listed = h.controller.listSessions(1, 20, req);
    assertThat(listed.data().total()).isEqualTo(1);
    assertThat(listed.data().items()).extracting(AgentViews.Session::id).containsExactly(sessionId);
    assertThat(h.controller.listSessions(1, 20, request(null)).requestId()).isEmpty();

    var detail = h.controller.getSession(sessionId, null, req);
    assertThat(detail.data().session().id()).isEqualTo(sessionId);
    assertThat(detail.data().messages()).isEmpty();

    h.llm.enqueueText("控制器回答");
    var createdRun = h.controller.createRun(sessionId,
        new AgentRequests.CreateAgentRunRequest("请回答", null, null), req);
    long runId = createdRun.data().runId();
    assertThat(createdRun.data().sessionId()).isEqualTo(sessionId);
    assertThat(createdRun.data().userMessageId()).isPositive();

    var runDetail = h.controller.getRun(runId, request("req_run_get"));
    assertThat(runDetail.requestId()).isEqualTo("req_run_get");
    assertThat(runDetail.data().run().status()).isEqualTo(AgentRunStatus.SUCCEEDED);
    assertThat(runDetail.data().traceEvents()).isNotEmpty();

    MockHttpServletResponse response = new MockHttpServletResponse();
    h.controller.streamRun(runId, 0, req, response);
    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(response.getContentType()).startsWith("text/event-stream");
    assertThat(response.getCharacterEncoding()).isEqualTo("UTF-8");
    assertThat(response.getHeader("Cache-Control")).isEqualTo("no-cache");
    assertThat(response.getHeader("X-Accel-Buffering")).isEqualTo("no");
    String body = response.getContentAsString();
    assertThat(body).contains("id: 1\nevent: run_started\ndata: {")
        .contains("event: run_finished").contains("\n\n");

    var deleted = h.controller.deleteSession(sessionId, request("req_delete"));
    assertThat(deleted.requestId()).isEqualTo("req_delete");
    assertThat(deleted.data()).isNull();
    assertThat(h.sessions.findById(sessionId)).isEmpty();
  }

  @Test
  void streamRejectsInvalidOwnershipAndAfterSeqBeforeWritingHeaders() {
    AgentTestHarness h = new AgentTestHarness();
    var session = h.newSession();
    h.llm.enqueueText("ok");
    long runId = h.startRun(session.id(), "hi").runId();

    MockHttpServletResponse negative = new MockHttpServletResponse();
    assertThatThrownBy(() -> h.controller.streamRun(runId, -1, request(null), negative))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThat(negative.getContentType()).isNull();
    assertThat(negative.isCommitted()).isFalse();

    h.core.switchTo(AgentTestHarness.USER_OUTSIDER);
    MockHttpServletResponse outsider = new MockHttpServletResponse();
    assertThatThrownBy(() -> h.controller.streamRun(runId, 0, request(null), outsider))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThat(outsider.getContentType()).isNull();
    assertThat(outsider.isCommitted()).isFalse();

    h.core.switchTo(AgentTestHarness.USER_ADMIN);
    MockHttpServletResponse admin = new MockHttpServletResponse();
    assertThatThrownBy(() -> h.controller.streamRun(runId, 0, request(null), admin))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThat(admin.getContentType()).isNull();
    assertThat(admin.isCommitted()).isFalse();

    h.core.switchTo(AgentTestHarness.USER_MAIN);
    MockHttpServletResponse missing = new MockHttpServletResponse();
    assertThatThrownBy(() -> h.controller.streamRun(999L, 0, request(null), missing))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.NOT_FOUND));
    assertThat(missing.getContentType()).isNull();
  }

  @Test
  void cancelApproveAndRejectEndpointsReturnDocumentedShapes() {
    AgentTestHarness h = new AgentTestHarness();
    MockHttpServletRequest req = request("req_actions");

    // Confirm through controller.
    var s1 = h.newSession("确认", List.of());
    h.llm.enqueueToolCall("q1", "create_question",
        "{\"title\":\"确认创建\",\"questionText\":\"?\",\"sourceMessageIds\":[]}");
    long run1 = h.startRun(s1.id(), "创建").runId();
    long approval1 = h.approvals.findByToolCallId(
        h.toolCalls.findByRunId(run1).get(0).id()).orElseThrow().id();
    h.llm.enqueueText("确认后完成");
    var confirmed = h.controller.confirmApproval(approval1, null, req);
    assertThat(confirmed.requestId()).isEqualTo("req_actions");
    assertThat(confirmed.data().approvalId()).isEqualTo(approval1);
    assertThat(confirmed.data().decision()).isEqualTo(ApprovalDecision.APPROVED);
    assertThat(confirmed.data().toolStatus()).isEqualTo(ToolCallStatus.SUCCEEDED);

    // Reject through controller with explicit note.
    var s2 = h.newSession("拒绝", List.of());
    h.llm.enqueueToolCall("q2", "create_question",
        "{\"title\":\"拒绝创建\",\"questionText\":\"?\",\"sourceMessageIds\":[]}");
    long run2 = h.startRun(s2.id(), "创建").runId();
    long approval2 = h.approvals.findByToolCallId(
        h.toolCalls.findByRunId(run2).get(0).id()).orElseThrow().id();
    h.llm.enqueueText("拒绝后完成");
    var rejected = h.controller.rejectApproval(approval2,
        new AgentRequests.RejectApprovalRequest("不创建"), req);
    assertThat(rejected.data().decision()).isEqualTo(ApprovalDecision.REJECTED);
    assertThat(rejected.data().toolStatus()).isEqualTo(ToolCallStatus.REJECTED);
    assertThat(rejected.data().message()).isEqualTo("已取消执行");

    // Reject with optional body omitted (null).
    var s3 = h.newSession("无理由拒绝", List.of());
    h.llm.enqueueToolCall("q3", "create_question",
        "{\"title\":\"再次拒绝\",\"questionText\":\"?\",\"sourceMessageIds\":[]}");
    long run3 = h.startRun(s3.id(), "创建").runId();
    long approval3 = h.approvals.findByToolCallId(
        h.toolCalls.findByRunId(run3).get(0).id()).orElseThrow().id();
    var rejectedNoBody = h.controller.rejectApproval(approval3, null, req);
    assertThat(rejectedNoBody.data().toolStatus()).isEqualTo(ToolCallStatus.REJECTED);

    // Cancel endpoint on a waiting approval.
    var s4 = h.newSession("取消", List.of());
    h.llm.enqueueToolCall("q4", "create_task",
        "{\"eventId\":2,\"text\":\"任务\",\"sourceMessageIds\":[]}");
    long run4 = h.startWithEvidence(s4.id(), "创建任务").runId();
    long tool4 = h.toolCalls.findByRunId(run4).get(0).id();
    var cancelled = h.controller.cancelRun(run4, req);
    assertThat(cancelled.data().status()).isEqualTo(AgentRunStatus.CANCELLED);
    assertThat(cancelled.requestId()).isEqualTo("req_actions");
    assertThat(h.toolCalls.findById(tool4).orElseThrow().status())
        .isEqualTo(ToolCallStatus.CANCELLED);
    assertThat(h.workbench.taskCreates).isEmpty();
    assertThat(h.workbench.questionCreates.size()).isEqualTo(1);
  }

  @Test
  void requestDtoValidationMatchesOpenApiConstraints() {
    try (var factory = Validation.buildDefaultValidatorFactory()) {
      Validator validator = factory.getValidator();

      assertThat(validator.validate(new AgentRequests.CreateAgentSessionRequest("t".repeat(201),
          List.of()))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.CreateAgentSessionRequest(null, null)))
          .isEmpty();

      assertThat(validator.validate(new AgentRequests.CreateAgentRunRequest(" ", null, null)))
          .extracting(v -> ((ConstraintViolation<?>) v).getPropertyPath().toString())
          .contains("content");
      assertThat(validator.validate(new AgentRequests.CreateAgentRunRequest("x".repeat(501),
          null, null))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.CreateAgentRunRequest("合法", null, 1L)))
          .isEmpty();

      assertThat(validator.validate(new AgentRequests.RejectApprovalRequest("n".repeat(501))))
          .isNotEmpty();
      assertThat(validator.validate(new AgentRequests.RejectApprovalRequest(null))).isEmpty();

      assertThat(validator.validate(new AgentRequests.SkillUpsertRequest("名称", null, "提示",
          List.of(), true))).isEmpty();
      assertThat(validator.validate(new AgentRequests.SkillUpsertRequest("", null, "提示",
          List.of(), true))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.SkillUpsertRequest("名称", null, "",
          List.of(), true))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.SkillUpsertRequest("名称", null, "提示",
          null, true))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.SkillUpsertRequest("名称", null, "提示",
          List.of(), null))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.SkillEnabledRequest(null))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.SkillEnabledRequest(false))).isEmpty();

      var validModel = new AgentRequests.ModelConfigUpdateRequest(
          "https://api.example.test/v1", "model", null, 0.3, 2048, 55);
      assertThat(validator.validate(validModel)).isEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigUpdateRequest(
          "", "model", null, 0.3, 2048, 55))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigUpdateRequest(
          "https://api.example.test", "", null, 0.3, 2048, 55))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigUpdateRequest(
          "https://api.example.test", "model", null, -0.1, 2048, 55))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigUpdateRequest(
          "https://api.example.test", "model", null, 2.1, 2048, 55))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigUpdateRequest(
          "https://api.example.test", "model", null, 0.3, 0, 55))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigUpdateRequest(
          "https://api.example.test", "model", null, 0.3, 32769, 55))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigUpdateRequest(
          "https://api.example.test", "model", null, 0.3, 2048, 0))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigUpdateRequest(
          "https://api.example.test", "model", null, 0.3, 2048, 601))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigUpdateRequest(
          "https://api.example.test", "model", "k".repeat(501), 0.3, 2048, 55))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigUpdateRequest(
          "https://api.example.test", "model", null, null, 2048, 55))).isNotEmpty();

      assertThat(validator.validate(new AgentRequests.ModelConfigTestRequest(
          "https://api.example.test", "model", null, 120))).isEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigTestRequest(
          "https://api.example.test", "model", null, 121))).isNotEmpty();
      assertThat(validator.validate(new AgentRequests.ModelConfigTestRequest(
          "https://api.example.test", "model", "k".repeat(501), null))).isNotEmpty();
    }
  }
}
