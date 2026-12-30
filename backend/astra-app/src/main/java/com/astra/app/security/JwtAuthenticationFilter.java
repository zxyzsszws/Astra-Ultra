package com.astra.app.security;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.api.JwtTokenVerifier;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Mounted only in the Spring Security chain. */
final class JwtAuthenticationFilter extends OncePerRequestFilter {
  private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
  private static final String BEARER = "Bearer ";

  private final JwtTokenVerifier tokens;
  private final CurrentUserProvider users;
  private final ObjectMapper json;

  JwtAuthenticationFilter(JwtTokenVerifier tokens, CurrentUserProvider users, ObjectMapper json) {
    this.tokens = tokens;
    this.users = users;
    this.json = json;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    return !path.startsWith("/api/")
        || ("POST".equals(request.getMethod()) && "/api/auth/login".equals(path));
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                  FilterChain chain) throws IOException, ServletException {
    var headers = request.getHeaders(HttpHeaders.AUTHORIZATION);
    if (!headers.hasMoreElements()) {
      chain.doFilter(request, response);
      return;
    }

    String authorization = headers.nextElement();
    if (headers.hasMoreElements() || authorization.indexOf(',') >= 0
        || !authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
      SecurityConfig.reject(json, request, response, ErrorCode.UNAUTHORIZED, "请先登录");
      return;
    }

    CurrentUser user;
    try {
      long userId = tokens.verify(authorization.substring(BEARER.length()).strip());
      user = users.requireActive(userId);
      if (user.status() != CurrentUser.AccountStatus.ACTIVE) {
        throw new BusinessException(ErrorCode.AUTH_ACCOUNT_DISABLED, "账号已停用，请联系系统管理员");
      }
    } catch (BusinessException ex) {
      SecurityConfig.reject(json, request, response, ex.code(), ex.getMessage());
      return;
    } catch (RuntimeException ex) {
      log.warn("Could not load the authenticated account ({})", ex.getClass().getSimpleName());
      SecurityConfig.reject(json, request, response, ErrorCode.INTERNAL_ERROR, "服务内部错误");
      return;
    }

    var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name()));
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, authorities));
    SecurityContextHolder.setContext(context);
    chain.doFilter(request, response);
  }
}
