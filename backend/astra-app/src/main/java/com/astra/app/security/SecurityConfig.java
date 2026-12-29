package com.astra.app.security;

import com.astra.common.api.ApiError;
import com.astra.common.error.ErrorCode;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.api.JwtTokenVerifier;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
  @Bean
  SecurityFilterChain apiSecurity(HttpSecurity http, ObjectMapper json, JwtTokenVerifier tokens,
                                  CurrentUserProvider users,
                                  UrlBasedCorsConfigurationSource astraCors) throws Exception {
    // Bearer-only API. No session, form login or browser-managed credentials.
    return http.csrf(AbstractHttpConfigurer::disable)
        .cors(cors -> cors.configurationSource(astraCors))
        .addFilterBefore(new JwtAuthenticationFilter(tokens, users, json),
            UsernamePasswordAuthenticationFilter.class)
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth -> auth
            .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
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

  @Bean
  UrlBasedCorsConfigurationSource astraCors(
      @Value("${astra.security.cors-allowed-origins:}") String configuredOrigins) {
    List<String> origins = Arrays.stream(configuredOrigins.split(","))
        .map(String::strip).filter(origin -> !origin.isEmpty()).distinct().toList();
    if (origins.stream().anyMatch(origin -> origin.contains("*"))) {
      throw new IllegalArgumentException("CORS origins must be explicitly listed");
    }
    var cors = new CorsConfiguration();
    cors.setAllowedOrigins(origins);
    cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE,
        "X-Idempotency-Key", "Last-Event-ID"));
    cors.setExposedHeaders(List.of("X-Request-Id"));
    cors.setAllowCredentials(false);
    var source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", cors);
    return source;
  }

  static void reject(ObjectMapper json, HttpServletRequest request, HttpServletResponse response,
                             ErrorCode code, String message) throws IOException {
    response.setStatus(code.httpStatus());
    if (code.httpStatus() == 401) {
      response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
    }
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    json.writeValue(response.getOutputStream(), new ApiError(code, message, (String) request.getAttribute("requestId")));
  }
}
