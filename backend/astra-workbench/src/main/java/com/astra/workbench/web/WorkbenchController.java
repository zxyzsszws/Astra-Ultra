package com.astra.workbench.web;

import com.astra.common.api.ApiResponse;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.CurrentUserProvider;
import com.astra.workbench.query.WorkbenchReadModel;
import com.astra.workbench.query.WorkbenchSupport;
import com.astra.workbench.reply.WorkbenchReplyService;
import com.astra.workbench.todo.PersonalTodoService;
import com.astra.workbench.web.dto.WorkbenchDtos;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Workbench REST controller; routing/validation only, all business rules live in services. */
@RestController
@RequestMapping("/api/workbench")
public class WorkbenchController {
    private final WorkbenchReadModel readModel;
    private final WorkbenchReplyService replyService;
    private final PersonalTodoService personalTodoService;
    private final CurrentUserProvider currentUsers;

    public WorkbenchController(WorkbenchReadModel readModel, WorkbenchReplyService replyService,
                               PersonalTodoService personalTodoService,
                               CurrentUserProvider currentUsers) {
        this.readModel = readModel;
        this.replyService = replyService;
        this.personalTodoService = personalTodoService;
        this.currentUsers = currentUsers;
    }

    @GetMapping("/events")
    public ApiResponse<WorkbenchDtos.EventPage> listEvents(
        @RequestParam(defaultValue = "mine") String filter,
        @RequestParam(required = false) String quickFilter,
        @RequestParam(required = false) String q,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int pageSize,
        HttpServletRequest request) {
        CurrentUser actor = currentUsers.requireCurrent();
        return ApiResponse.ok(requestId(request),
            readModel.listEvents(actor, filter, quickFilter, q, page, pageSize));
    }

    @GetMapping("/candidates")
    public ApiResponse<WorkbenchDtos.CandidatePage> listCandidates(
        @RequestParam(required = false) String type,
        @RequestParam(required = false) String q,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int pageSize,
        HttpServletRequest request) {
        CurrentUser actor = currentUsers.requireCurrent();
        return ApiResponse.ok(requestId(request),
            readModel.listCandidates(actor, type, q, page, pageSize));
    }

    @GetMapping("/events/overviews")
    public ApiResponse<List<WorkbenchDtos.EventOverview>> listEventOverviews(
        @RequestParam(required = false) List<Long> eventIds,
        HttpServletRequest request) {
        CurrentUser actor = currentUsers.requireCurrent();
        return ApiResponse.ok(requestId(request),
            readModel.listEventOverviews(actor, eventIds));
    }

    @GetMapping("/items/{itemType}/{itemId}")
    public ApiResponse<WorkbenchDtos.WorkbenchDetail> getItem(
        @PathVariable String itemType, @PathVariable long itemId, HttpServletRequest request) {
        CurrentUser actor = currentUsers.requireCurrent();
        return ApiResponse.ok(requestId(request), readModel.getItem(actor, itemType, itemId));
    }

    @GetMapping("/conversations/{conversationId}/questions")
    public ApiResponse<WorkbenchDtos.ConversationQuestionPage> listConversationQuestions(
        @PathVariable long conversationId,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int pageSize,
        HttpServletRequest request) {
        CurrentUser actor = currentUsers.requireCurrent();
        return ApiResponse.ok(requestId(request),
            readModel.listConversationQuestions(actor, conversationId, page, pageSize));
    }

    @PostMapping("/replies")
    public ApiResponse<WorkbenchDtos.ReplyResultDto> reply(
        @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody WorkbenchDtos.ReplyRequest body, HttpServletRequest request) {
        CurrentUser actor = currentUsers.requireCurrent();
        String requestId = requestId(request);
        return ApiResponse.ok(requestId,
            replyService.reply(actor, body, idempotencyKey, requestId));
    }

    @PutMapping("/tasks/{taskId}/personal-todo")
    public ApiResponse<WorkbenchDtos.PersonalTodoDto> upsertPersonalTodo(
        @PathVariable long taskId, @Valid @RequestBody WorkbenchDtos.PersonalTodoRequest body,
        HttpServletRequest request) {
        CurrentUser actor = currentUsers.requireCurrent();
        return ApiResponse.ok(requestId(request),
            personalTodoService.upsert(actor, taskId, body, requestId(request)));
    }

    @DeleteMapping("/tasks/{taskId}/personal-todo")
    public ApiResponse<Void> deletePersonalTodo(@PathVariable long taskId, HttpServletRequest request) {
        CurrentUser actor = currentUsers.requireCurrent();
        personalTodoService.delete(actor, taskId, requestId(request));
        return ApiResponse.ok(requestId(request), null);
    }

    private String requestId(HttpServletRequest request) {
        Object attribute = request.getAttribute("requestId");
        if (attribute instanceof String id && !id.isBlank()) {
            return id;
        }
        return WorkbenchSupport.requestId();
    }
}
