package com.astra.core.support;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** 管理/审计接口的 Asia/Shanghai 时间转换（与数据库 DATETIME 口径一致）。 */
public final class CoreTimes {
  public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

  private CoreTimes() {}

  public static OffsetDateTime toOffset(LocalDateTime value) {
    return value == null ? null : value.atZone(ZONE).toOffsetDateTime();
  }

  public static LocalDateTime toLocal(OffsetDateTime value) {
    return value == null ? null : value.atZoneSameInstant(ZONE).toLocalDateTime();
  }

  public static LocalDateTime now() {
    return LocalDateTime.now(ZONE);
  }
}
