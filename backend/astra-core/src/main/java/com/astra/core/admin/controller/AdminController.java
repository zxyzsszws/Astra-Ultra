package com.astra.core.admin.controller;

import com.astra.common.api.ApiResponse;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.admin.dto.AdminViews.AdminUser;
import com.astra.core.admin.dto.AdminViews.AdminUserList;
import com.astra.core.admin.dto.AdminViews.AdminUserRoleRequest;
import com.astra.core.admin.dto.AdminViews.AdminUserStatusRequest;
import com.astra.core.admin.dto.AdminViews.AuditLogPage;
import com.astra.core.admin.service.AdminUserService;
import com.astra.core.admin.service.AuditQueryService;
import com.astra.core.api.AuditAction;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.web.RequestIds;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 系统管理（FR-ADMIN-01/04/05）：用户与权限、审计日志只读查询。生产安全链限制为 ADMIN。 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {
  private final CurrentUserProvider currentUsers;
  private final AdminUserService adminUsers;
  private final AuditQueryService auditLogs;

  public AdminController(CurrentUserProvider currentUsers, AdminUserService adminUsers,
                         AuditQueryService auditLogs) {
    this.currentUsers = currentUsers;
    this.adminUsers = adminUsers;
    this.auditLogs = auditLogs;
  }

  @GetMapping("/users")
  @PreAuthorize("hasRole('ADMIN')")
  public ApiResponse<AdminUserList> listUsers(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) Long departmentId,
      @RequestParam(required = false) CurrentUser.Role role,
      @RequestParam(required = false) CurrentUser.AccountStatus status,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int pageSize,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    // Spring 的 Long 绑定会将空串转为 null，并接受十六进制和内嵌空格。
    String[] values = request.getParameterValues("departmentId");
    if (values != null && (values.length != 1 || !values[0].matches("[0-9]+"))) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "部门编号必须为正整数");
    }
    return ApiResponse.ok(RequestIds.of(request),
        adminUsers.list(actor, q, departmentId, role, status, page, pageSize));
  }

  @PatchMapping("/users/{userId}/status")
  public ApiResponse<AdminUser> changeStatus(@PathVariable long userId,
                                             @Valid @RequestBody AdminUserStatusRequest body,
                                             HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request),
        adminUsers.changeStatus(actor, userId, body.status(), RequestIds.of(request)));
  }

  @PatchMapping("/users/{userId}/role")
  public ApiResponse<AdminUser> changeRole(@PathVariable long userId,
                                           @Valid @RequestBody AdminUserRoleRequest body,
                                           HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request),
        adminUsers.changeRole(actor, userId, body.role(), RequestIds.of(request)));
  }

  @GetMapping("/audit-logs")
  public ApiResponse<AuditLogPage> listAuditLogs(
      @RequestParam(required = false)
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
      @RequestParam(required = false)
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
      @RequestParam(required = false) Long actorId,
      @RequestParam(required = false) AuditAction actionType,
      @RequestParam(required = false) String q,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int pageSize,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(RequestIds.of(request),
        auditLogs.list(actor, from, to, actorId, actionType, q, page, pageSize));
  }
}
