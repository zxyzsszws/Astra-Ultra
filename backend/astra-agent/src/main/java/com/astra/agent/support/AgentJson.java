package com.astra.agent.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.util.List;
import java.util.Map;

/** Small JSON helper around the injected mapper. Never logs values (they may be sensitive). */
public final class AgentJson {
  private AgentJson() {}

  public static ObjectMapper defaultMapper() {
    return JsonMapper.builder()
        .findAndAddModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .build();
  }

  public static String write(ObjectMapper mapper, Object value) {
    try {
      return mapper.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalArgumentException("JSON serialization failed", ex);
    }
  }

  public static <T> T read(ObjectMapper mapper, String json, Class<T> type) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return mapper.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalArgumentException("JSON parsing failed", ex);
    }
  }

  public static <T> T read(ObjectMapper mapper, String json, TypeReference<T> type) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return mapper.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalArgumentException("JSON parsing failed", ex);
    }
  }

  @SuppressWarnings("unchecked")
  public static Map<String, Object> readMap(ObjectMapper mapper, String json) {
    if (json == null || json.isBlank()) {
      return Map.of();
    }
    try {
      return mapper.readValue(json, new TypeReference<Map<String, Object>>() {});
    } catch (JsonProcessingException ex) {
      throw new IllegalArgumentException("JSON object parsing failed", ex);
    }
  }

  public static List<Object> readList(ObjectMapper mapper, String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      return mapper.readValue(json, new TypeReference<List<Object>>() {});
    } catch (JsonProcessingException ex) {
      throw new IllegalArgumentException("JSON array parsing failed", ex);
    }
  }
}
