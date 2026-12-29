package com.astra.core.chat.controller;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.chat.service.ChatStreamService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 聊天 SSE 流（GET /api/chat/stream）。已认证业务用户阻塞式建流（技术方案 §5.1）；
 * 管理员在业务角色校验处 403，不建立事件流（#8 契约）。
 */
@RestController
public class ChatStreamController {
  private final CurrentUserProvider currentUsers;
  private final ChatStreamService streams;

  public ChatStreamController(CurrentUserProvider currentUsers, ChatStreamService streams) {
    this.currentUsers = currentUsers;
    this.streams = streams;
  }

  @GetMapping(path = "/api/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public void stream(HttpServletRequest request, HttpServletResponse response) throws IOException {
    CurrentUser actor = currentUsers.requireCurrent();
    if (actor.role() == CurrentUser.Role.ADMIN) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "系统管理员不能订阅业务会话流");
    }
    response.setStatus(200);
    response.setContentType("text/event-stream;charset=UTF-8");
    response.setCharacterEncoding("UTF-8");
    response.setHeader("Cache-Control", "no-cache");
    response.setHeader("X-Accel-Buffering", "no");
    try {
      response.flushBuffer();
      streams.stream(actor.userId(), response.getOutputStream());
    } catch (IOException ignored) {
      // 客户端断开；重连后通过 REST 拉取增量兜底。
    }
  }
}
