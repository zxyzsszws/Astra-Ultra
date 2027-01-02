package com.astra.core.admin.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.admin.dto.AdminViews.AdminUser;
import com.astra.core.admin.dto.AdminViews.AdminUserList;
import com.astra.core.admin.dto.AdminViews.AdminUserStats;
import com.astra.core.admin.dto.AdminViews.DepartmentOption;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.identity.dto.IdentityViews.UserSummary;
import com.astra.core.identity.entity.IamDepartment;
import com.astra.core.identity.entity.IamUser;
import com.astra.core.identity.mapper.IamDepartmentMapper;
import com.astra.core.identity.mapper.IamUserMapper;
import com.astra.core.identity.service.UserViewAssembler;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 系统管理用户与权限（FR-ADMIN-01/FR-AUTH-05）：账号查询与统计、启停、角色修改。
 * 内置管理员不可停用；不能停用当前登录账号；任何导致启用管理员为 0 的变更被拒绝。
 */
@Service
public class AdminUserService {
  private static final int MAX_PAGE_SIZE = 100;
  private static final int MAX_KEYWORD_LENGTH = 100;

  private final IamUserMapper users;
  private final IamDepartmentMapper departments;
  private final UserViewAssembler assembler;
  private final AdminGuard guard;
  private final AuditService audit;

  public AdminUserService(IamUserMapper users, IamDepartmentMapper departments,
                          UserViewAssembler assembler, AdminGuard guard, AuditService audit) {
    this.users = users;
    this.departments = departments;
    this.assembler = assembler;
    this.guard = guard;
    this.audit = audit;
  }

  /** 四项条件取交集后分页，统计和部门选项始终基于全部账号（含停用）。 */
  @Transactional(readOnly = true)
  public AdminUserList list(CurrentUser actor, String q, Long departmentId,
                            CurrentUser.Role role, CurrentUser.AccountStatus status,
                            int page, int pageSize) {
    guard.requireAdmin(actor);
    validatePaging(page, pageSize);
    if (departmentId != null && departmentId < 1) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "部门编号必须为正整数");
    }
    String keyword = q == null ? "" : q.trim();
    if (keyword.length() > MAX_KEYWORD_LENGTH) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "搜索关键词过长");
    }
    List<Long> matchedDepartmentIds = keyword.isEmpty() ? List.of()
        : departments.selectList(new LambdaQueryWrapper<IamDepartment>()
                .select(IamDepartment::getId).like(IamDepartment::getName, keyword))
            .stream().map(IamDepartment::getId).toList();

    LambdaQueryWrapper<IamUser> query = filter(keyword, matchedDepartmentIds, departmentId, role, status);
    long total = users.selectCount(query);
    List<IamUser> rows = total == 0 ? List.of()
        : users.selectList(query
            .orderByAsc(IamUser::getId)
            .last("LIMIT " + ((long) (page - 1) * pageSize) + "," + pageSize));
    return new AdminUserList(stats(), toViews(rows), page, pageSize, total, departmentOptions());
  }

  private List<DepartmentOption> departmentOptions() {
    return departments.selectList(new LambdaQueryWrapper<IamDepartment>()
            .select(IamDepartment::getId, IamDepartment::getName)
            .inSql(IamDepartment::getId, "SELECT department_id FROM iam_user")
            .orderByAsc(IamDepartment::getId))
        .stream().map(d -> new DepartmentOption(d.getId(), d.getName())).toList();
  }

  @Transactional(rollbackFor = Exception.class)
  public AdminUser changeStatus(CurrentUser actor, long userId,
                                CurrentUser.AccountStatus newStatus, String requestId) {
    CurrentUser admin = guard.requireAdmin(actor);
    // 统一加锁顺序：可能减少启用管理员的操作先锁启用管理员集合（id 升序），再锁目标账号。
    // 避免两个管理员同时自降级/停用时，各自先持目标锁再互相等待启用管理员行而死锁。
    List<IamUser> activeAdmins = newStatus == CurrentUser.AccountStatus.DISABLED
        ? lockActiveAdmins() : List.of();
    IamUser target = lockTarget(userId);
    if (newStatus == CurrentUser.AccountStatus.DISABLED) {
      if (Boolean.TRUE.equals(target.getIsBuiltin())) {
        throw new BusinessException(ErrorCode.CONFLICT, "内置系统管理员账号不可停用");
      }
      if (target.getId() == admin.userId()) {
        throw new BusinessException(ErrorCode.CONFLICT, "不能停用当前登录账号");
      }
      if (isActiveAdmin(target) && activeAdmins.size() <= 1) {
        throw new BusinessException(ErrorCode.CONFLICT, "至少保留一个启用的系统管理员账号");
      }
    }
    if (newStatus.name().equals(target.getStatus())) {
      return view(target);
    }
    target.setStatus(newStatus.name());
    users.update(null, new LambdaUpdateWrapper<IamUser>()
        .eq(IamUser::getId, userId).set(IamUser::getStatus, newStatus.name()));
    AuditAction action = newStatus == CurrentUser.AccountStatus.ACTIVE
        ? AuditAction.ACCOUNT_ENABLED : AuditAction.ACCOUNT_DISABLED;
    audit.append(admin, new AuditService.Entry(action, AuditTarget.USER, target.getId(),
        target.getAccount(), (newStatus == CurrentUser.AccountStatus.ACTIVE ? "启用账号 " : "停用账号 ")
            + target.getAccount(), AuditService.Result.SUCCESS, requestId));
    return view(target);
  }

  @Transactional(rollbackFor = Exception.class)
  public AdminUser changeRole(CurrentUser actor, long userId, CurrentUser.Role newRole,
                              String requestId) {
    CurrentUser admin = guard.requireAdmin(actor);
    // 角色调整为非 ADMIN 可能减少启用管理员；先锁启用管理员集合，再锁目标，顺序与降级/停用一致。
    List<IamUser> activeAdmins = newRole == CurrentUser.Role.ADMIN
        ? List.of() : lockActiveAdmins();
    IamUser target = lockTarget(userId);
    String oldRole = target.getRole();
    if (newRole.name().equals(oldRole)) {
      return view(target);
    }
    if (isActiveAdmin(target) && newRole != CurrentUser.Role.ADMIN
        && activeAdmins.size() <= 1) {
      throw new BusinessException(ErrorCode.CONFLICT, "至少保留一个启用的系统管理员账号");
    }
    target.setRole(newRole.name());
    users.update(null, new LambdaUpdateWrapper<IamUser>()
        .eq(IamUser::getId, userId).set(IamUser::getRole, newRole.name()));
    audit.append(admin, new AuditService.Entry(AuditAction.ACCOUNT_ROLE_CHANGED, AuditTarget.USER,
        target.getId(), target.getAccount(),
        "修改账号角色 " + target.getAccount() + "：" + oldRole + " -> " + newRole.name(),
        AuditService.Result.SUCCESS, requestId));
    return view(target);
  }

  private LambdaQueryWrapper<IamUser> filter(String keyword, List<Long> matchedDepartmentIds,
                                             Long departmentId, CurrentUser.Role role,
                                             CurrentUser.AccountStatus status) {
    LambdaQueryWrapper<IamUser> wrapper = new LambdaQueryWrapper<>();
    wrapper.eq(departmentId != null, IamUser::getDepartmentId, departmentId);
    if (role != null) {
      wrapper.eq(IamUser::getRole, role.name());
    }
    if (status != null) {
      wrapper.eq(IamUser::getStatus, status.name());
    }
    if (!keyword.isEmpty()) {
      wrapper.and(inner -> {
        inner.like(IamUser::getAccount, keyword)
            .or().like(IamUser::getName, keyword)
            .or().like(IamUser::getPosition, keyword)
            .or().like(IamUser::getRole, keyword);
        if (!matchedDepartmentIds.isEmpty()) {
          inner.or().in(IamUser::getDepartmentId, matchedDepartmentIds);
        }
      });
    }
    return wrapper;
  }

  private AdminUserStats stats() {
    List<IamUser> rows = users.selectList(new LambdaQueryWrapper<IamUser>()
        .select(IamUser::getRole, IamUser::getStatus));
    int active = 0;
    int disabled = 0;
    Map<String, Integer> roleCounts = new LinkedHashMap<>();
    for (CurrentUser.Role role : CurrentUser.Role.values()) {
      roleCounts.put(role.name(), 0);
    }
    for (IamUser row : rows) {
      if ("ACTIVE".equals(row.getStatus())) {
        active++;
      } else if ("DISABLED".equals(row.getStatus())) {
        disabled++;
      }
      roleCounts.merge(row.getRole(), 1, Integer::sum);
    }
    return new AdminUserStats(rows.size(), active, disabled, roleCounts);
  }

  private List<AdminUser> toViews(List<IamUser> rows) {
    if (rows.isEmpty()) {
      return List.of();
    }
    Map<Long, UserSummary> summaries = assembler.summarize(
        rows.stream().map(IamUser::getId).toList());
    List<AdminUser> result = new ArrayList<>();
    for (IamUser row : rows) {
      UserSummary summary = summaries.get(row.getId());
      if (summary != null) {
        result.add(new AdminUser(row.getId(), summary.account(), summary.name(),
            summary.departmentId(), summary.departmentName(), summary.position(), summary.role(),
            summary.status(), summary.leaderId(), summary.leaderName(),
            Boolean.TRUE.equals(row.getIsBuiltin())));
      }
    }
    return result;
  }

  private AdminUser view(IamUser row) {
    Map<Long, UserSummary> summaries = assembler.summarize(List.of(row.getId()));
    UserSummary summary = summaries.get(row.getId());
    return new AdminUser(row.getId(), summary.account(), summary.name(), summary.departmentId(),
        summary.departmentName(), summary.position(), summary.role(), summary.status(),
        summary.leaderId(), summary.leaderName(), Boolean.TRUE.equals(row.getIsBuiltin()));
  }

  private IamUser lockTarget(long userId) {
    IamUser target = users.lockById(userId);
    if (target == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND, "账号不存在");
    }
    return target;
  }

  private boolean isActiveAdmin(IamUser user) {
    return CurrentUser.Role.ADMIN.name().equals(user.getRole())
        && CurrentUser.AccountStatus.ACTIVE.name().equals(user.getStatus());
  }

  private List<IamUser> lockActiveAdmins() {
    List<IamUser> admins = users.lockActiveAdmins();
    // 查询固定 ORDER BY id；可能减少启用管理员的路径必须先调用本方法，再锁目标账号。
    return admins == null ? List.of() : admins;
  }

  private void validatePaging(int page, int pageSize) {
    if (page < 1) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "页码必须大于等于 1");
    }
    if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "每页条数必须在 1 到 100 之间");
    }
  }
}
