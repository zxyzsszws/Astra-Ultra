package com.astra.agent.run;

public enum ToolCallStatus {
  PROPOSED,
  PENDING_APPROVAL,
  APPROVED,
  REJECTED,
  EXECUTING,
  SUCCEEDED,
  FAILED,
  CANCELLED;

  public boolean terminal() {
    return this == SUCCEEDED || this == FAILED || this == REJECTED || this == CANCELLED;
  }
}
