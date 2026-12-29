package com.astra.core.chat.controller;

import com.astra.common.api.ApiResponse;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.api.MessageCommand;
import com.astra.core.chat.dto.ChatViews.ConversationDetail;
import com.astra.core.chat.dto.ChatViews.ConversationPage;
import com.astra.core.chat.dto.ChatViews.DirectConversationRequest;
import com.astra.core.chat.dto.ChatViews.MessagePage;
import com.astra.core.chat.dto.ChatViews.MessageView;
import com.astra.core.chat.dto.ChatViews.SendMessageRequest;
import com.astra.core.chat.dto.ChatViews.SendMessageResult;
import com.astra.core.chat.service.ChatQueryService;
import com.astra.core.web.RequestIds;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 会话与消息接口（FR-MSG-01～05/08/11）。普通聊天发送固定 intent=chat、不带 questionId、
 * 不改问题状态；绑定问题的答复走 workbench 的 /api/workbench/replies。
 */
@RestController
@RequestMapping("/api/conversations")
public class ConversationController {
  private final CurrentUserProvider currentUsers;
  private final ChatQueryService chats;
  private final MessageCommand messageCommand;

  public ConversationController(CurrentUserProvider currentUsers, ChatQueryService chats,
                                MessageCommand messageCommand) {
    this.currentUsers = currentUsers;
    this.chats = chats;
    this.messageCommand = messageCommand;
  }

  @GetMapping
  public ApiResponse<ConversationPage> list(
      @RequestParam(required = false) String q,
      @RequestParam(defaultValue = "all") String filter,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int pageSize,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request),
        chats.listConversations(actor, filter, q, page, pageSize));
  }

  @PostMapping("/direct")
  public ApiResponse<ConversationDetail> openDirect(
      @Valid @RequestBody DirectConversationRequest body, HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request),
        chats.openDirectConversation(actor, body.userId()));
  }

  @GetMapping("/{conversationId}")
  public ApiResponse<ConversationDetail> detail(@PathVariable long conversationId,
                                                HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request), chats.getConversation(actor, conversationId));
  }

  @GetMapping("/{conversationId}/messages")
  public ApiResponse<MessagePage> messages(@PathVariable long conversationId,
                                           @RequestParam(required = false) Long beforeId,
                                           @RequestParam(required = false) Long afterId,
                                           @RequestParam(required = false) Integer limit,
                                           HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request),
        chats.listMessages(actor, conversationId, beforeId, afterId, limit));
  }

  @PostMapping("/{conversationId}/messages")
  public ApiResponse<SendMessageResult> send(
      @PathVariable long conversationId,
      @Valid @RequestBody SendMessageRequest body,
      @RequestHeader(name = "X-Idempotency-Key", required = false) String idempotencyKey,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    MessageCommand.Send command = new MessageCommand.Send(conversationId, body.content(),
        body.replyToMessageId(),
        body.mentionedUserIds() == null ? Set.of() : body.mentionedUserIds(),
        idempotencyKey, "chat");
    MessageCommand.Result result = messageCommand.send(actor, command);
    MessageView view = chats.messageView(result.message().id());
    return ApiResponse.ok(RequestIds.of(request),
        new SendMessageResult(result.deduplicated(), view));
  }
}
