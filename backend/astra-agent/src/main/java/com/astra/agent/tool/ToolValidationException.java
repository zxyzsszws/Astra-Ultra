package com.astra.agent.tool;

/** Safe validation failure that may be shown to the model and UI. */
public class ToolValidationException extends RuntimeException {
  public ToolValidationException(String message) {
    super(message);
  }
}
