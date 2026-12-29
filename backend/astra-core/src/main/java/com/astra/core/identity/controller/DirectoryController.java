package com.astra.core.identity.controller;

import com.astra.common.api.ApiResponse;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.chat.dto.ChatViews.ConversationPage;
import com.astra.core.chat.service.ChatQueryService;
import com.astra.core.identity.dto.IdentityViews.DepartmentView;
import com.astra.core.identity.dto.IdentityViews.UserPage;
import com.astra.core.identity.dto.IdentityViews.UserProfile;
import com.astra.core.identity.service.DirectoryService;
import com.astra.core.web.RequestIds;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 通讯录接口（FR-DIR-01～05；群聊列表复用会话摘要）。 */
@RestController
@RequestMapping("/api/directory")
public class DirectoryController {
  private final CurrentUserProvider currentUsers;
  private final DirectoryService directory;
  private final ChatQueryService chats;

  public DirectoryController(CurrentUserProvider currentUsers, DirectoryService directory,
                             ChatQueryService chats) {
    this.currentUsers = currentUsers;
    this.directory = directory;
    this.chats = chats;
  }

  @GetMapping("/departments")
  public ApiResponse<java.util.List<DepartmentView>> departments(HttpServletRequest request) {
    return ApiResponse.ok(RequestIds.of(request), directory.listDepartments());
  }

  @GetMapping("/users")
  public ApiResponse<UserPage> users(@RequestParam(required = false) String q,
                                     @RequestParam(required = false) Long departmentId,
                                     @RequestParam(defaultValue = "1") int page,
                                     @RequestParam(defaultValue = "20") int pageSize,
                                     HttpServletRequest request) {
    return ApiResponse.ok(RequestIds.of(request),
        directory.searchUsers(q, departmentId, page, pageSize));
  }

  @GetMapping("/users/{userId}")
  public ApiResponse<UserProfile> profile(@PathVariable long userId, HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request), directory.getProfile(actor, userId));
  }

  @GetMapping("/groups")
  public ApiResponse<ConversationPage> groups(@RequestParam(required = false) String q,
                                              @RequestParam(defaultValue = "1") int page,
                                              @RequestParam(defaultValue = "20") int pageSize,
                                              HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request),
        chats.listConversations(actor, "group", q, page, pageSize));
  }
}
