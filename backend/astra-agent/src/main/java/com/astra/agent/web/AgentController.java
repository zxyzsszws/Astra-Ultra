package com.astra.agent.web;

import com.astra.agent.approval.AgentApprovalService;
import com.astra.agent.runtime.AgentChatService;
import com.astra.agent.session.AgentContextRef;
import com.astra.agent.view.AgentViews;
import com.astra.common.api.ApiResponse;
import com.astra.common.api.PageResult;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.CurrentUserProvider;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Business-user Agent endpoints (sessions, runs, SSE, approvals). */
@RestController
@RequestMapping("/api/agent")
public class AgentController {
  private final CurrentUserProvider currentUsers;
  private final AgentChatService chatService;
  private final AgentApprovalService approvalService;
  private final AgentSseService sseService;

  public AgentController(CurrentUserProvider currentUsers, AgentChatService chatService,
                         AgentApprovalService approvalService, AgentSseService sseService) {
    this.currentUsers = currentUsers;
    this.chatService = chatService;
    this.approvalService = approvalService;
    this.sseService = sseService;
  }

  @GetMapping("/sessions")
  public ApiResponse<PageResult<AgentViews.Session>> listSessions(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int pageSize,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(requestId(request), chatService.listSessions(actor, page, pageSize));
  }

  @PostMapping("/sessions")
  public ApiResponse<AgentViews.Session> createSession(
      @Valid @RequestBody AgentRequests.CreateAgentSessionRequest body,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    AgentViews.Session session = chatService.createSession(actor, body.title(),
        body.contextRefs(), requestId(request));
    return ApiResponse.ok(requestId(request), session);
  }

  @GetMapping("/sessions/{sessionId}")
  public ApiResponse<AgentViews.SessionDetail> getSession(
      @PathVariable long sessionId,
      @RequestParam(required = false) Long beforeMessageId,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(requestId(request),
        chatService.getSessionDetail(actor, sessionId, beforeMessageId));
  }

  @DeleteMapping("/sessions/{sessionId}")
  public ApiResponse<Object> deleteSession(@PathVariable long sessionId,
                                           HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    chatService.deleteSession(actor, sessionId, requestId(request));
    return ApiResponse.ok(requestId(request), null);
  }

  @PostMapping("/sessions/{sessionId}/runs")
  public ApiResponse<AgentViews.RunCreated> createRun(
      @PathVariable long sessionId,
      @Valid @RequestBody AgentRequests.CreateAgentRunRequest body,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    AgentViews.RunCreated created = chatService.createRun(actor, sessionId, body.content(),
        body.contextRefs(), body.skillId(), requestId(request));
    return ApiResponse.ok(requestId(request), created);
  }

  @GetMapping("/runs/active")
  public ApiResponse<AgentViews.RunSummary> active(HttpServletRequest request) {
    return ApiResponse.ok(requestId(request), chatService.active(currentUsers.requireCurrent()));
  }

  @GetMapping("/runs/{runId}")
  public ApiResponse<AgentViews.RunDetail> getRun(@PathVariable long runId,
                                                  HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(requestId(request), chatService.getRunDetail(actor, runId));
  }

  @GetMapping("/runs/{runId}/stream")
  public void streamRun(@PathVariable long runId,
                        @RequestParam(defaultValue = "0") int afterSeq,
                        HttpServletRequest request,
                        HttpServletResponse response) {
    CurrentUser actor = currentUsers.requireCurrent();
    chatService.requireOwnedRun(actor, runId);
    if (afterSeq < 0) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "afterSeq 不能为负数");
    }
    response.setStatus(200);
    response.setContentType("text/event-stream;charset=UTF-8");
    response.setCharacterEncoding("UTF-8");
    response.setHeader("Cache-Control", "no-cache");
    response.setHeader("X-Accel-Buffering", "no");
    try {
      response.flushBuffer();
      sseService.stream(runId, afterSeq, response.getOutputStream(), () ->
          chatService.requireOwnedRun(currentUsers.requireActive(actor.userId()), runId));
    } catch (IOException ignored) {
      // Client disconnected; the stream is replayable via afterSeq.
    }
  }

  @PostMapping("/runs/{runId}/cancel")
  public ApiResponse<AgentViews.RunSummary> cancelRun(@PathVariable long runId,
                                                      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(requestId(request),
        chatService.cancelRun(actor, runId, requestId(request)));
  }

  @GetMapping("/approvals/{approvalId}")
  public ApiResponse<AgentViews.PendingApproval> pendingApproval(@PathVariable long approvalId,
      HttpServletRequest request, HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    return ApiResponse.ok(requestId(request),
        approvalService.pending(currentUsers.requireCurrent(), approvalId));
  }

  @PostMapping("/approvals/{approvalId}/confirm")
  public ApiResponse<AgentViews.ApprovalResult> confirmApproval(
      @PathVariable long approvalId, @RequestBody(required = false) com.fasterxml.jackson.databind.JsonNode body,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    java.util.Map<String, Object> args = null;
    if (body != null) {
      if (body.size() != 1 || !body.path("arguments").isObject()) {
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, "请提交完整确认参数");
      }
      args = com.astra.agent.support.AgentJson.defaultMapper().convertValue(body.get("arguments"),
          new com.fasterxml.jackson.core.type.TypeReference<>() {});
    }
    return ApiResponse.ok(requestId(request),
        approvalService.confirm(actor, approvalId, args, requestId(request)));
  }

  @PostMapping("/approvals/{approvalId}/reject")
  public ApiResponse<AgentViews.ApprovalResult> rejectApproval(
      @PathVariable long approvalId,
      @Valid @RequestBody(required = false) AgentRequests.RejectApprovalRequest body,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    String note = body == null ? null : body.note();
    return ApiResponse.ok(requestId(request),
        approvalService.reject(actor, approvalId, note, requestId(request)));
  }

  private static String requestId(HttpServletRequest request) {
    Object value = request == null ? null : request.getAttribute("requestId");
    return value == null ? "" : String.valueOf(value);
  }
}
