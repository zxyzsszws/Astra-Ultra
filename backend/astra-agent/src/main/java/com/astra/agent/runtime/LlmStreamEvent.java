package com.astra.agent.runtime;

/** Incremental events produced by an {@link LlmClient} stream. */
public sealed interface LlmStreamEvent
    permits LlmStreamEvent.TextDelta,
        LlmStreamEvent.ToolCallDelta,
        LlmStreamEvent.Completed,
        LlmStreamEvent.Failed {

  record TextDelta(String delta) implements LlmStreamEvent {
    public TextDelta {
      if (delta == null) {
        throw new IllegalArgumentException("delta is required");
      }
    }
  }

  /**
   * Tool call fragment. Continuation fragments may omit {@code id} and {@code name}; argument
   * deltas are concatenated in index order by the harness.
   */
  record ToolCallDelta(int index, String id, String name, String argumentsDelta)
      implements LlmStreamEvent {
    public ToolCallDelta {
      if (index < 0) {
        throw new IllegalArgumentException("index must not be negative");
      }
      argumentsDelta = argumentsDelta == null ? "" : argumentsDelta;
    }
  }

  record Completed(String finishReason) implements LlmStreamEvent {
    public Completed {
      finishReason = finishReason == null || finishReason.isBlank() ? "stop" : finishReason;
    }
  }

  record Failed(String code, String message, boolean retryable) implements LlmStreamEvent {
    public Failed {
      if (code == null || code.isBlank()) {
        throw new IllegalArgumentException("code is required");
      }
      message = message == null ? "" : message;
    }
  }
}
