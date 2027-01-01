package com.astra.agent.model;

/** Server-internal model configuration including the decrypted key. Never serialize or log. */
public record RuntimeModelConfig(
    String baseUrl,
    String model,
    String apiKey,
    double temperature,
    int maxTokens,
    int timeoutSeconds) {
  @Override
  public String toString() {
    return "RuntimeModelConfig[baseUrl=" + baseUrl + ", model=" + model + ", apiKey=****, "
        + "temperature=" + temperature + ", maxTokens=" + maxTokens + ", timeoutSeconds="
        + timeoutSeconds + "]";
  }
}
