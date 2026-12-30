package com.astra.core.identity.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.core.api.JwtTokenVerifier;
import com.astra.core.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

/**
 * JWT 签发与校验（HS256，sub=userId，jti/iat/exp）。只签发最小声明，不写入角色/状态；
 * 校验仅解析出 userId，账号当前状态由 CurrentUserProvider.requireActive 从数据库确认。
 * #14 的 app 侧 JwtAuthenticationFilter 可直接复用本组件。
 */
@Component
public class JwtTokenService implements JwtTokenVerifier {
  private final SecretKey key;
  private final Duration ttl;

  public JwtTokenService(JwtProperties properties) {
    byte[] bytes = properties.secret().getBytes(StandardCharsets.UTF_8);
    if (bytes.length < 32) {
      throw new IllegalStateException("astra.jwt.secret 长度不足 32 字节");
    }
    this.key = Keys.hmacShaKeyFor(bytes);
    this.ttl = Duration.ofMinutes(properties.expireMinutes());
  }

  public record Issued(String token, Instant expiresAt) {}

  public Issued issue(long userId) {
    Instant now = Instant.now();
    Instant expiresAt = now.plus(ttl);
    String token = Jwts.builder()
        .subject(String.valueOf(userId))
        .id(UUID.randomUUID().toString())
        .issuedAt(Date.from(now))
        .expiration(Date.from(expiresAt))
        .signWith(key)
        .compact();
    return new Issued(token, expiresAt);
  }

  /** 解析 Bearer 令牌并返回 userId；过期抛 TOKEN_EXPIRED，无效/缺失抛 UNAUTHORIZED。 */
  @Override
  public long verify(String token) {
    try {
      Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
      return Long.parseLong(claims.getSubject());
    } catch (ExpiredJwtException ex) {
      throw new BusinessException(ErrorCode.TOKEN_EXPIRED, "登录已过期，请重新登录");
    } catch (JwtException | IllegalArgumentException ex) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录");
    }
  }
}
