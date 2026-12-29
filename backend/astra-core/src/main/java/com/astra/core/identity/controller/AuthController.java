package com.astra.core.identity.controller;

import com.astra.common.api.ApiResponse;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.identity.dto.IdentityViews.LoginRequest;
import com.astra.core.identity.dto.IdentityViews.LoginResult;
import com.astra.core.identity.dto.IdentityViews.UserProfile;
import com.astra.core.identity.service.AuthService;
import com.astra.core.identity.service.DirectoryService;
import com.astra.core.web.RequestIds;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 认证接口（POST /api/auth/login 由安全链放行；其余要求已认证）。 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {
  private final CurrentUserProvider currentUsers;
  private final AuthService auth;
  private final DirectoryService directory;

  public AuthController(CurrentUserProvider currentUsers, AuthService auth,
                        DirectoryService directory) {
    this.currentUsers = currentUsers;
    this.auth = auth;
    this.directory = directory;
  }

  @PostMapping("/login")
  public ApiResponse<LoginResult> login(@Valid @RequestBody LoginRequest body,
                                        HttpServletRequest request) {
    String requestId = RequestIds.of(request);
    return ApiResponse.ok(requestId, auth.login(body.account(), body.password(), requestId));
  }

  @GetMapping("/me")
  public ApiResponse<UserProfile> me(HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request), directory.getSelfProfile(actor));
  }

  @PostMapping("/logout")
  public ApiResponse<Void> logout(HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    auth.logout(actor, RequestIds.of(request));
    return ApiResponse.ok(RequestIds.of(request), null);
  }
}
