package com.astra.agent.model;

import java.time.OffsetDateTime;

public record ModelConfig(
    long id,
    String baseUrl,
    String model,
    String apiKeyEncrypted,
    double temperature,
    int maxTokens,
    int timeoutSeconds,
    Long updatedBy,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt) {
  public ModelConfig {
    baseUrl = baseUrl == null ? "" : baseUrl;
    model = model == null ? "" : model;
    apiKeyEncrypted = apiKeyEncrypted == null ? "" : apiKeyEncrypted;
  }

  public ModelConfig withId(long value) {
    return new ModelConfig(value, baseUrl, model, apiKeyEncrypted, temperature, maxTokens,
        timeoutSeconds, updatedBy, createdAt, updatedAt);
  }
}
