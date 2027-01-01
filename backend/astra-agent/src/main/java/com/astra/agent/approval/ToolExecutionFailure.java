package com.astra.agent.approval;

/** Internal signal that an approved tool execution failed; carries only a client-safe message. */
public class ToolExecutionFailure extends RuntimeException {
  private final String safeMessage;

  public ToolExecutionFailure(String safeMessage, Throwable cause) {
    super(safeMessage, cause);
    this.safeMessage = safeMessage;
  }

  public String safeMessage() {
    return safeMessage;
  }
}
