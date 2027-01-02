package com.astra.agent.tool;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Small deterministic JSON-Schema subset validator for the tool contracts.
 * Supports object/array/string/integer/number/boolean, required, properties,
 * additionalProperties=false, enum, min/maxLength, minimum/maximum, items, min/maxItems
 * and nullable=true. Avoids adding an unapproved dependency.
 */
public final class ToolArgumentValidator {
  private ToolArgumentValidator() {}

  public static void validate(Map<String, Object> schema, Map<String, Object> arguments) {
    if (arguments == null) {
      throw new ToolValidationException("参数必须为 JSON 对象");
    }
    validateValue(schema, arguments, "参数");
  }

  @SuppressWarnings("unchecked")
  private static void validateValue(Map<String, Object> schema, Object value, String path) {
    boolean nullable = Boolean.TRUE.equals(schema.get("nullable"));
    if (value == null) {
      if (!nullable) {
        throw new ToolValidationException(path + " 不能为空");
      }
      return;
    }
    Object enumValue = schema.get("enum");
    if (enumValue instanceof Collection<?> allowed && !allowed.contains(value)) {
      throw new ToolValidationException(path + " 取值不在允许范围内");
    }
    String type = String.valueOf(schema.getOrDefault("type", "object"));
    switch (type) {
      case "object" -> validateObject(schema, value, path);
      case "array" -> validateArray(schema, value, path);
      case "string" -> validateString(schema, value, path);
      case "integer" -> validateInteger(schema, value, path);
      case "number" -> validateNumber(schema, value, path);
      case "boolean" -> {
        if (!(value instanceof Boolean)) {
          throw new ToolValidationException(path + " 必须为布尔值");
        }
      }
      default -> throw new ToolValidationException(path + " 类型校验失败");
    }
  }

  @SuppressWarnings("unchecked")
  private static void validateObject(Map<String, Object> schema, Object value, String path) {
    if (!(value instanceof Map<?, ?> raw)) {
      throw new ToolValidationException(path + " 必须为对象");
    }
    Map<String, Object> object = (Map<String, Object>) raw;
    Map<String, Object> properties = schema.get("properties") instanceof Map<?, ?> p
        ? (Map<String, Object>) p : Map.of();
    if (schema.get("required") instanceof Collection<?> required) {
      for (Object key : required) {
        Object v = object.get(String.valueOf(key));
        if (v == null && !isNullableProperty(properties, String.valueOf(key))) {
          throw new ToolValidationException("缺少必填参数 " + key);
        }
      }
    }
    if (Boolean.FALSE.equals(schema.get("additionalProperties"))) {
      for (String key : object.keySet()) {
        if (!properties.containsKey(key)) {
          throw new ToolValidationException("包含不支持的参数");
        }
      }
    }
    for (Map.Entry<String, Object> entry : object.entrySet()) {
      Object propertySchema = properties.get(entry.getKey());
      if (propertySchema instanceof Map<?, ?> ps) {
        validateValue((Map<String, Object>) ps, entry.getValue(), entry.getKey());
      }
    }
  }

  private static boolean isNullableProperty(Map<String, Object> properties, String key) {
    Object p = properties.get(key);
    return p instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("nullable"));
  }

  private static void validateArray(Map<String, Object> schema, Object value, String path) {
    if (!(value instanceof List<?> list)) {
      throw new ToolValidationException(path + " 必须为数组");
    }
    if (schema.get("minItems") instanceof Number min && list.size() < min.intValue()) {
      throw new ToolValidationException(path + " 元素数量不足");
    }
    if (schema.get("maxItems") instanceof Number max && list.size() > max.intValue()) {
      throw new ToolValidationException(path + " 元素数量过多");
    }
    if (schema.get("items") instanceof Map<?, ?> itemSchema) {
      for (int i = 0; i < list.size(); i++) {
        validateValue(castMap(itemSchema), list.get(i), path + "[" + i + "]");
      }
    }
  }

  private static void validateString(Map<String, Object> schema, Object value, String path) {
    if (!(value instanceof String text)) {
      throw new ToolValidationException(path + " 必须为字符串");
    }
    if (schema.get("minLength") instanceof Number min && text.length() < min.intValue()) {
      throw new ToolValidationException(path + " 长度不能小于 " + min.intValue());
    }
    if (schema.get("maxLength") instanceof Number max && text.length() > max.intValue()) {
      throw new ToolValidationException(path + " 长度不能超过 " + max.intValue());
    }
    if (schema.get("minLength") instanceof Number min && min.intValue() > 0 && text.isBlank()) {
      throw new ToolValidationException(path + " 不能为空");
    }
  }

  private static void validateInteger(Map<String, Object> schema, Object value, String path) {
    if (!(value instanceof Long || value instanceof Integer || value instanceof Short
        || value instanceof Byte || value instanceof Double d && Math.abs(d) < 9_007_199_254_740_992L
            && d == Math.rint(d))) {
      throw new ToolValidationException(path + " 必须为整数");
    }
    validateRange(schema, ((Number) value).longValue(), path);
  }

  private static void validateNumber(Map<String, Object> schema, Object value, String path) {
    if (!(value instanceof Number number)) {
      throw new ToolValidationException(path + " 必须为数字");
    }
    double d = number.doubleValue();
    if (Double.isNaN(d) || Double.isInfinite(d)) {
      throw new ToolValidationException(path + " 必须为有限数字");
    }
    validateRange(schema, d, path);
  }

  private static void validateRange(Map<String, Object> schema, double value, String path) {
    if (schema.get("minimum") instanceof Number min && value < min.doubleValue()) {
      throw new ToolValidationException(path + " 小于最小值");
    }
    if (schema.get("maximum") instanceof Number max && value > max.doubleValue()) {
      throw new ToolValidationException(path + " 大于最大值");
    }
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> castMap(Object value) {
    return (Map<String, Object>) value;
  }
}
