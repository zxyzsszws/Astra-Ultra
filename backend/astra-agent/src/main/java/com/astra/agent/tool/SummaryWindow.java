package com.astra.agent.tool;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;

record SummaryWindow(String scope, OffsetDateTime from, OffsetDateTime to) {
  private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");

  static SummaryWindow parse(Clock clock, Map<String, Object> args) {
    var today = LocalDate.now(clock.withZone(BEIJING));
    String range = ToolArgs.optString(args, "range");
    Integer days = ToolArgs.optInt(args, "timeRange");
    boolean dates = args.containsKey("fromDate") || args.containsKey("toDate");
    if (args.containsKey("messageIds")) {
      if (dates || days != null || range != null && !"SELECTED".equals(range)) throw invalid();
      return new SummaryWindow("SELECTED", null, null);
    }
    if (days != null && (range != null || dates || days != 1 && days != 7 && days != 30)) throw invalid();
    if (range == null) range = dates ? "DATE_RANGE" : "TODAY";
    if (dates && !"DATE_RANGE".equals(range)) throw invalid();
    LocalDate start = today;
    LocalDate end = today;
    switch (range) {
      case "ALL" -> { return new SummaryWindow("ALL", null, null); }
      case "TODAY" -> start = today.minusDays(days == null ? 0 : days - 1);
      case "YESTERDAY" -> start = end = today.minusDays(1);
      case "LAST_7_DAYS" -> start = today.minusDays(6);
      case "LAST_30_DAYS" -> start = today.minusDays(29);
      case "DATE_RANGE" -> {
        try {
          start = LocalDate.parse(String.valueOf(args.get("fromDate")));
          end = LocalDate.parse(String.valueOf(args.get("toDate")));
        } catch (DateTimeParseException ex) {
          throw invalid();
        }
        if (end.isBefore(start) || start.getYear() < 1000 || end.getYear() > 9998) throw invalid();
      }
      default -> throw invalid();
    }
    return new SummaryWindow("DATE_RANGE", start.atStartOfDay(BEIJING).toOffsetDateTime(),
        end.plusDays(1).atStartOfDay(BEIJING).toOffsetDateTime());
  }

  Map<String, Object> coverage(String state, int read, int processed, String reason) {
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("scope", scope);
    if (from != null) {
      result.put("fromInclusive", java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(from));
      result.put("toExclusive", java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(to));
    }
    result.put("readCount", read);
    result.put("processedCount", processed);
    result.put("state", state);
    if (reason != null) result.put("reason", reason);
    else result.put("totalCount", read);
    return result;
  }

  private static ToolValidationException invalid() {
    return new ToolValidationException("请选择单一摘要范围并核对起止日期");
  }
}
