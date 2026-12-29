package com.astra.core.identity.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.identity.dto.IdentityViews.LoginResult;
import com.astra.core.identity.dto.IdentityViews.UserProfile;
import com.astra.core.identity.entity.IamUser;
import com.astra.core.identity.mapper.IamUserMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 登录/退出（FR-AUTH-01～04）。凭据错误与账号不存在统一 401 UNAUTHORIZED；
 * 仅密码正确且账号停用时返回 401 AUTH_ACCOUNT_DISABLED（#7 契约）。
 */
@Service
public class AuthService {
  private final IamUserMapper users;
  private final JwtTokenService tokens;
  private final AuditService audit;
  private final DirectoryService directory;
  private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

  public AuthService(IamUserMapper users, JwtTokenService tokens, AuditService audit,
                     DirectoryService directory) {
    this.users = users;
    this.tokens = tokens;
    this.audit = audit;
    this.directory = directory;
  }

  public LoginResult login(String account, String password, String requestId) {
    IamUser user = users.selectOne(
        new LambdaQueryWrapper<IamUser>().eq(IamUser::getAccount, account));
    if (user == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
      audit.append(null, new AuditService.Entry(AuditAction.AUTH_LOGIN_FAILED, AuditTarget.USER,
          user == null ? null : user.getId(), account, "登录失败：账号或密码错误",
          AuditService.Result.FAILED, requestId));
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "账号或密码错误");
    }
    if (!"ACTIVE".equals(user.getStatus())) {
      audit.append(null, new AuditService.Entry(AuditAction.AUTH_LOGIN_FAILED, AuditTarget.USER,
          user.getId(), account, "登录失败：账号已停用", AuditService.Result.FAILED, requestId));
      throw new BusinessException(ErrorCode.AUTH_ACCOUNT_DISABLED, "账号已停用，请联系系统管理员");
    }
    CurrentUser current = new CurrentUser(user.getId(), CurrentUser.Role.valueOf(user.getRole()),
        user.getAccount(), user.getName(), user.getDepartmentId(),
        CurrentUser.AccountStatus.valueOf(user.getStatus()));
    JwtTokenService.Issued issued = tokens.issue(current.userId());
    UserProfile profile = directory.getSelfProfile(current);
    audit.append(current, new AuditService.Entry(AuditAction.AUTH_LOGIN, AuditTarget.USER,
        current.userId(), current.account(), "登录成功", AuditService.Result.SUCCESS, requestId));
    return new LoginResult(issued.token(),
        ZonedDateTime.ofInstant(issued.expiresAt(), ZoneId.of("Asia/Shanghai")).toOffsetDateTime(),
        profile);
  }

  public void logout(CurrentUser actor, String requestId) {
    audit.append(actor, new AuditService.Entry(AuditAction.AUTH_LOGOUT, AuditTarget.USER,
        actor.userId(), actor.account(), "退出登录", AuditService.Result.SUCCESS, requestId));
  }
}
