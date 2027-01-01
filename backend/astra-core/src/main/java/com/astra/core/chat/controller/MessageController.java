package com.astra.core.chat.controller;

import com.astra.common.api.ApiResponse;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.chat.dto.ChatViews.MessageCandidatePage;
import com.astra.core.chat.dto.ChatViews.MessageContext;
import com.astra.core.chat.service.ChatQueryService;
import com.astra.core.web.RequestIds;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 消息上下文接口（FR-MSG-07：来源消息定位）。 */
@RestController
public class MessageController {
  private final CurrentUserProvider currentUsers;
  private final ChatQueryService chats;

  public MessageController(CurrentUserProvider currentUsers, ChatQueryService chats) {
    this.currentUsers = currentUsers;
    this.chats = chats;
  }

  @GetMapping("/api/messages/candidates")
  public ApiResponse<MessageCandidatePage> candidates(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) Long conversationId,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int pageSize,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request),
        chats.searchMessages(actor, q, conversationId, page, pageSize));
  }

  @GetMapping("/api/messages/{messageId}")
  public ApiResponse<MessageContext> context(@PathVariable long messageId,
                                             @RequestParam(defaultValue = "6") int before,
                                             @RequestParam(defaultValue = "6") int after,
                                             HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request),
        chats.getMessageContext(actor, messageId, before, after));
  }
}
