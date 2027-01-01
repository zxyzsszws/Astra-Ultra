package com.astra.core.admin.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.CurrentUserProvider;
import org.springframework.stereotype.Component;

/** 管理员接口的服务层身份复核：每次从数据库重读当前角色，非 ADMIN 一律 403。 */
@Component
public class AdminGuard {
  private final CurrentUserProvider currentUsers;

  public AdminGuard(CurrentUserProvider currentUsers) {
    this.currentUsers = currentUsers;
  }

  public CurrentUser requireAdmin(CurrentUser actor) {
    if (actor == null) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录");
    }
    CurrentUser active = currentUsers.requireActive(actor.userId());
    if (active.role() != CurrentUser.Role.ADMIN) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "仅系统管理员可执行该操作");
    }
    return active;
  }
}
