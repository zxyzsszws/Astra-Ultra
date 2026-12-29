package com.astra.core.identity.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import org.springframework.stereotype.Component;

/** 内部使用的 actor 校验：先经 requireActive 重读数据库，再按需拒绝管理员进入业务数据。 */
@Component
public class IdentityAccessService {
  private final CurrentUserServiceImpl users;

  public IdentityAccessService(CurrentUserServiceImpl users) {
    this.users = users;
  }

  public CurrentUser requireActiveUser(CurrentUser actor) {
    if (actor == null) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录");
    }
    return users.requireActive(actor.userId());
  }

  public CurrentUser requireBusinessUser(CurrentUser actor) {
    CurrentUser active = requireActiveUser(actor);
    if (active.role() == CurrentUser.Role.ADMIN) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "系统管理员不能访问业务会话");
    }
    return active;
  }
}
