package com.astra.core.support;

import com.astra.common.api.ApiError;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.identity.service.JwtTokenService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 测试专用安全链与异常翻译（镜像 astra-app 的 SecurityConfig / ApiExceptionHandler 与 #14 提案的
 * JwtAuthenticationFilter）。仅存在于测试源集，用于在 app 侧 JWT 接线（#14）落地前验证 core
 * 的登录、角色隔离、停用账号与 SSE 鉴权行为；不注册默认放行 Bean。
 */
@Configuration
@EnableWebSecurity
@Import(CoreTestSecurityConfiguration.TestApiExceptionHandler.class)
public class CoreTestSecurityConfiguration {

  @Bean
  SecurityFilterChain coreTestSecurityChain(HttpSecurity http, JwtTokenService tokens,
                                            CurrentUserProvider currentUsers,
                                            ObjectMapper json) throws Exception {
    return http.csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .addFilterBefore(new TestJwtAuthenticationFilter(tokens, currentUsers, json),
            UsernamePasswordAuthenticationFilter.class)
        .authorizeHttpRequests(auth -> auth
            .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
            .requestMatchers("/api/admin/**").hasRole("ADMIN")
            .requestMatchers("/api/auth/**").authenticated()
            .requestMatchers("/api/**").hasAnyRole("FRONTLINE", "OPS", "MANAGER")
            .anyRequest().denyAll())
        .exceptionHandling(errors -> errors
            .authenticationEntryPoint((req, res, ex) ->
                reject(json, req, res, ErrorCode.UNAUTHORIZED, "请先登录"))
            .accessDeniedHandler((req, res, ex) ->
                reject(json, req, res, ErrorCode.FORBIDDEN, "无权限执行该操作")))
        .build();
  }

  /** 注册在安全链之前（securityFilterChain order=-100，此处取 HIGHEST_PRECEDENCE）。 */
  @Bean
  FilterRegistrationBean<TestRequestIdFilter> testRequestIdFilterRegistration() {
    FilterRegistrationBean<TestRequestIdFilter> registration =
        new FilterRegistrationBean<>(new TestRequestIdFilter());
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
    return registration;
  }

  private static void reject(ObjectMapper json, HttpServletRequest request,
                             HttpServletResponse response, ErrorCode code, String message)
      throws IOException {
    response.setStatus(code.httpStatus());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    json.writeValue(response.getOutputStream(),
        new ApiError(code, message, (String) request.getAttribute("requestId")));
  }

  /** #14 提案的最小 JWT 过滤器实现：Bearer → verify → requireActive → SecurityContext。 */
  static final class TestJwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtTokenService tokens;
    private final CurrentUserProvider currentUsers;
    private final ObjectMapper json;

    TestJwtAuthenticationFilter(JwtTokenService tokens, CurrentUserProvider currentUsers,
                                ObjectMapper json) {
      this.tokens = tokens;
      this.currentUsers = currentUsers;
      this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws IOException, ServletException {
      String header = request.getHeader("Authorization");
      if (header != null && header.startsWith("Bearer ")) {
        try {
          long userId = tokens.verify(header.substring(7));
          CurrentUser user = currentUsers.requireActive(userId);
          UsernamePasswordAuthenticationToken authentication =
              new UsernamePasswordAuthenticationToken(user, null,
                  List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name())));
          SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (BusinessException ex) {
          SecurityContextHolder.clearContext();
          response.setStatus(ex.code().httpStatus());
          response.setContentType(MediaType.APPLICATION_JSON_VALUE);
          json.writeValue(response.getOutputStream(),
              new ApiError(ex.code(), ex.getMessage(), (String) request.getAttribute("requestId")));
          return;
        }
      }
      chain.doFilter(request, response);
    }
  }

  /** 与 app 的 RequestIdFilter 同约定：属性 + 响应头 + MDC。 */
  static final class TestRequestIdFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws IOException, ServletException {
      String id = "req_" + UUID.randomUUID();
      request.setAttribute("requestId", id);
      response.setHeader("X-Request-Id", id);
      try (var ignored = MDC.putCloseable("requestId", id)) {
        chain.doFilter(request, response);
      }
    }
  }

  /** 测试内异常翻译（镜像 app 的 ApiExceptionHandler）。 */
  @RestControllerAdvice
  static class TestApiExceptionHandler {
    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ApiError> business(BusinessException ex, HttpServletRequest request) {
      return error(ex.code(), ex.getMessage(), request);
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, MethodArgumentTypeMismatchException.class,
        HttpMessageNotReadableException.class})
    ResponseEntity<ApiError> validation(HttpServletRequest request) {
      return error(ErrorCode.VALIDATION_ERROR, "参数格式或取值有误", request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception ex, HttpServletRequest request) {
      if (ex instanceof ErrorResponse web && web.getStatusCode().is4xxClientError()) {
        boolean missing = web.getStatusCode().value() == 404;
        return error(missing ? ErrorCode.NOT_FOUND : ErrorCode.BAD_REQUEST,
            missing ? "资源不存在" : "请求无效", request);
      }
      return error(ErrorCode.INTERNAL_ERROR, "服务内部错误", request);
    }

    private ResponseEntity<ApiError> error(ErrorCode code, String message,
                                           HttpServletRequest request) {
      return ResponseEntity.status(code.httpStatus())
          .body(new ApiError(code, message, (String) request.getAttribute("requestId")));
    }
  }
}
