package com.astra.core.chat.service;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** 数据库 DATETIME（Asia/Shanghai 口径）与 API OffsetDateTime 互转。 */
final class ChatTimes {
  private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

  private ChatTimes() {}

  static OffsetDateTime toOffset(LocalDateTime value) {
    return value == null ? null : value.atZone(ZONE).toOffsetDateTime();
  }

  static LocalDateTime toLocal(OffsetDateTime value) {
    return value == null ? null : value.atZoneSameInstant(ZONE).toLocalDateTime();
  }

  static LocalDateTime now() {
    return LocalDateTime.now(ZONE);
  }
}
