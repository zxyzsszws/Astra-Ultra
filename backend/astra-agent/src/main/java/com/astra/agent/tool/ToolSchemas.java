package com.astra.agent.tool;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builders for the JSON-schema maps exposed to the LLM and validated server-side. */
public final class ToolSchemas {
  private ToolSchemas() {}

  public static Map<String, Object> object(Map<String, Object> properties, List<String> required) {
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("type", "object");
    schema.put("additionalProperties", false);
    schema.put("properties", properties);
    schema.put("required", required);
    return schema;
  }

  public static Map<String, Object> string(Integer minLength, Integer maxLength, boolean nullable) {
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("type", "string");
    if (minLength != null) schema.put("minLength", minLength);
    if (maxLength != null) schema.put("maxLength", maxLength);
    if (nullable) schema.put("nullable", true);
    return schema;
  }

  public static Map<String, Object> integer(Integer minimum, Integer maximum, boolean nullable) {
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("type", "integer");
    if (minimum != null) schema.put("minimum", minimum);
    if (maximum != null) schema.put("maximum", maximum);
    if (nullable) schema.put("nullable", true);
    return schema;
  }

  public static Map<String, Object> arrayOf(Map<String, Object> items, Integer minItems, Integer maxItems) {
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("type", "array");
    schema.put("items", items);
    if (minItems != null) schema.put("minItems", minItems);
    if (maxItems != null) schema.put("maxItems", maxItems);
    return schema;
  }
}
