package com.astra.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 消息幂等参数（BR-13 时间窗秒数，默认 60）。 */
@ConfigurationProperties(prefix = "astra.message")
public record MessageProperties(long dedupeBucketSeconds) {
  public MessageProperties {
    if (dedupeBucketSeconds <= 0) {
      dedupeBucketSeconds = 60;
    }
  }
}
