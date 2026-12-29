package com.astra.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** JWT 签发参数（密钥与有效期由环境注入；与 app 配置 astra.jwt.* 对齐）。 */
@ConfigurationProperties(prefix = "astra.jwt")
public record JwtProperties(String secret, long expireMinutes) {
  public JwtProperties {
    if (secret == null || secret.isBlank()) {
      throw new IllegalArgumentException("astra.jwt.secret 未配置");
    }
    if (expireMinutes <= 0) {
      expireMinutes = 480;
    }
  }
}
