package com.astra.agent.support;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** Converts between MySQL DATETIME values and API OffsetDateTime values in the product zone. */
public final class AgentTime {
  public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

  private AgentTime() {}

  public static LocalDateTime toLocal(OffsetDateTime value) {
    return value == null ? null : value.atZoneSameInstant(ZONE).toLocalDateTime();
  }

  public static OffsetDateTime toOffset(LocalDateTime value) {
    return value == null ? null : value.atZone(ZONE).toOffsetDateTime();
  }
}
