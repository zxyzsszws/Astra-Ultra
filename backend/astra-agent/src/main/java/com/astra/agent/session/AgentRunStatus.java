package com.astra.agent.session;

public enum AgentRunStatus {
  RUNNING,
  WAITING_APPROVAL,
  SUCCEEDED,
  FAILED,
  CANCELLED,
  TIMEOUT;

  public boolean active() {
    return this == RUNNING || this == WAITING_APPROVAL;
  }

  public boolean terminal() {
    return !active();
  }
}
