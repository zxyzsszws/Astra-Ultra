package com.astra.agent.runtime;

/** Connection details for one model call. Never log or expose the API key. */
public record LlmConnection(String baseUrl, String apiKey) {
  public LlmConnection {
    if (baseUrl == null || baseUrl.isBlank()) {
      throw new IllegalArgumentException("baseUrl is required");
    }
    if (apiKey == null || apiKey.isBlank()) {
      throw new IllegalArgumentException("apiKey is required");
    }
  }

  @Override
  public String toString() {
    return "LlmConnection[baseUrl=" + baseUrl + ", apiKey=****]";
  }
}
