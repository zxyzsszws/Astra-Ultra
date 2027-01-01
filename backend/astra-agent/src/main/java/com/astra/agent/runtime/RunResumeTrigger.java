package com.astra.agent.runtime;

/** Decouples approval/cancel flows from the runtime loop implementation. */
public interface RunResumeTrigger {
  /** Schedule continuation of a run after an approval decision. */
  void resume(long runId, String requestId);
}
