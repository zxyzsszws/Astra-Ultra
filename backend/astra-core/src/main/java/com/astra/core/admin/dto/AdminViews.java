package com.astra.core.admin.dto;

import com.astra.common.security.CurrentUser;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** admin 域对外视图（与 docs/openapi.yaml 的 AdminUser/AdminUserList/AuditLogPage 对齐）。 */
public final class AdminViews {
  private AdminViews() {}

  public record AdminUser(long id, String account, String name, long departmentId,
                          String departmentName, String position, String role, String status,
                          Long leaderId, String leaderName, boolean builtin) {}

  public record AdminUserStats(int total, int active, int disabled, Map<String, Integer> roleCounts) {}

  public record DepartmentOption(long id, String name) {}

  public record AdminUserList(AdminUserStats stats, List<AdminUser> items, int page, int pageSize,
                              long total, List<DepartmentOption> departmentOptions) {}

  public record AdminUserStatusRequest(@NotNull CurrentUser.AccountStatus status) {}

  public record AdminUserRoleRequest(@NotNull CurrentUser.Role role) {}

  public record AuditLogItem(long id, OffsetDateTime occurredAt, Long actorId, String actorName,
                             String actionType, String targetType, Long targetId, String targetCode,
                             String summary, String result, String requestId, JsonNode detail) {}

  public record AuditLogPage(List<AuditLogItem> items, int page, int pageSize, long total) {}
}
