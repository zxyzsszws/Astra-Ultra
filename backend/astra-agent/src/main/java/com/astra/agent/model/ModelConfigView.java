package com.astra.agent.model;

import java.time.OffsetDateTime;

public record ModelConfigView(
    String baseUrl,
    String model,
    String apiKeyMasked,
    boolean hasApiKey,
    double temperature,
    int maxTokens,
    int timeoutSeconds,
    OffsetDateTime updatedAt,
    String updatedByName) {}
