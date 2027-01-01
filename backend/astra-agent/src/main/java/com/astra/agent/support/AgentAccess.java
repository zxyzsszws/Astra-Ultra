package com.astra.agent.support;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;

/** Server-side role and account guards for agent services (defense in depth behind app security). */
public final class AgentAccess {
  private AgentAccess() {}

  public static CurrentUser requireBusiness(CurrentUser actor) {
    if (actor == null) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录");
    }
    if (actor.status() != CurrentUser.AccountStatus.ACTIVE) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "账号已停用");
    }
    if (actor.role() == null || actor.role() == CurrentUser.Role.ADMIN) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "管理员不可使用 Agent 业务功能");
    }
    return actor;
  }

  public static CurrentUser requireAdmin(CurrentUser actor) {
    if (actor == null) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录");
    }
    if (actor.status() != CurrentUser.AccountStatus.ACTIVE) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "账号已停用");
    }
    if (actor.role() != CurrentUser.Role.ADMIN) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "仅系统管理员可执行该操作");
    }
    return actor;
  }
}
