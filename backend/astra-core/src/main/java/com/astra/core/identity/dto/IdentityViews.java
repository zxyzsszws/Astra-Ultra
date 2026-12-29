package com.astra.core.identity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

/** identity 域对外视图（Auth/Directory）。字段与 docs/openapi.yaml 对应 schema 对齐。 */
public final class IdentityViews {
  private IdentityViews() {}

  public record LoginRequest(@NotBlank @Size(max = 32) String account,
                             @NotBlank @Size(max = 100) String password) {}

  public record LoginResult(String token, OffsetDateTime expiresAt, UserProfile user) {}

  public record UserSummary(long id, String account, String name, long departmentId,
                            String departmentName, String position, String role, String status,
                            Long leaderId, String leaderName) {}

  public record UserProfile(long id, String account, String name, long departmentId,
                            String departmentName, String position, String role, String status,
                            Long leaderId, String leaderName, List<GroupRef> sharedGroups) {}

  public record GroupRef(long id, String code, String name, int memberCount) {}

  public record DepartmentView(long id, String name, int sortOrder, long memberCount) {}

  public record UserPage(List<UserSummary> items, int page, int pageSize, long total) {}
}
