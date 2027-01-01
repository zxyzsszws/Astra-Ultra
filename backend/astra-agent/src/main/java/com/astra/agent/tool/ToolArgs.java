package com.astra.agent.tool;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ToolArgs {
  private ToolArgs() {}

  static String optString(Map<String, Object> args, String key) {
    Object value = args.get(key);
    if (value == null) {
      return null;
    }
    String text = String.valueOf(value).trim();
    return text.isEmpty() ? null : text;
  }

  static Long optLong(Map<String, Object> args, String key) {
    Object value = args.get(key);
    if (value == null) {
      return null;
    }
    if (value instanceof Number number) {
      return number.longValue();
    }
    try {
      return Long.parseLong(String.valueOf(value).trim());
    } catch (NumberFormatException ex) {
      throw new ToolValidationException(key + " 必须为整数");
    }
  }

  static Integer optInt(Map<String, Object> args, String key) {
    Object value = args.get(key);
    if (value == null) {
      return null;
    }
    if (value instanceof Number number) {
      return number.intValue();
    }
    try {
      return Integer.parseInt(String.valueOf(value).trim());
    } catch (NumberFormatException ex) {
      throw new ToolValidationException(key + " 必须为整数");
    }
  }

  static List<Long> optLongList(Map<String, Object> args, String key) {
    Object value = args.get(key);
    if (value == null) {
      return List.of();
    }
    if (!(value instanceof List<?> list)) {
      throw new ToolValidationException(key + " 必须为整数数组");
    }
    List<Long> result = new ArrayList<>();
    for (Object item : list) {
      if (item instanceof Number number) {
        result.add(number.longValue());
      } else {
        try {
          result.add(Long.parseLong(String.valueOf(item).trim()));
        } catch (NumberFormatException ex) {
          throw new ToolValidationException(key + " 必须为整数数组");
        }
      }
    }
    return List.copyOf(result);
  }

  static String truncate(String text, int max) {
    if (text == null) {
      return "";
    }
    String trimmed = text.strip();
    return trimmed.length() <= max ? trimmed : trimmed.substring(0, max) + "…";
  }
}
