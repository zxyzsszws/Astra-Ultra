package com.astra.agent.runtime;

/**
 * Provider-neutral streaming client for OpenAI-compatible chat completions.
 *
 * <p>Implementations must never log prompts, API keys or upstream response bodies. Tests and CI
 * use deterministic scripted fakes instead of real network calls.
 */
public interface LlmClient {
  /** Opens one streaming call. The caller owns the returned stream and must close it. */
  LlmStream stream(LlmConnection connection, LlmRequest request);

  /** A single model response stream. */
  interface LlmStream extends AutoCloseable {
    /** Returns the next event, or {@code null} after the stream completed. */
    LlmStreamEvent nextEvent();

    @Override
    void close();
  }
}
