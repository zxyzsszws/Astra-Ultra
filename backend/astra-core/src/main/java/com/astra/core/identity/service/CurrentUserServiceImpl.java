package com.astra.core.identity.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.identity.entity.IamUser;
import com.astra.core.identity.mapper.IamUserMapper;
import com.astra.core.api.CurrentUserProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * CurrentUserProvider 生产实现：requireActive 每次从数据库读取当前账号状态与角色（不信任令牌内旧值），
 * 供请求过滤器和异步任务（如 Agent Run 所有人）使用；requireCurrent 从 SecurityContext 取当前请求身份。
 */
@Service
public class CurrentUserServiceImpl implements CurrentUserProvider {
  private final IamUserMapper users;

  public CurrentUserServiceImpl(IamUserMapper users) {
    this.users = users;
  }

  @Override
  public CurrentUser requireCurrent() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof CurrentUser principal)) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录");
    }
    return requireActive(principal.userId());
  }

  @Override
  public CurrentUser requireActive(long userId) {
    IamUser user = users.selectById(userId);
    if (user == null) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "当前账号不可用");
    }
    if (!"ACTIVE".equals(user.getStatus())) {
      throw new BusinessException(ErrorCode.AUTH_ACCOUNT_DISABLED, "账号已停用，请联系系统管理员");
    }
    return new CurrentUser(user.getId(), CurrentUser.Role.valueOf(user.getRole()), user.getAccount(),
        user.getName(), user.getDepartmentId(), CurrentUser.AccountStatus.valueOf(user.getStatus()));
  }
}
