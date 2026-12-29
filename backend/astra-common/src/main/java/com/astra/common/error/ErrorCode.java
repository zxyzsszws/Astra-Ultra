package com.astra.common.error;

public enum ErrorCode {
  BAD_REQUEST(400),
  VALIDATION_ERROR(400),
  UNAUTHORIZED(401),
  TOKEN_EXPIRED(401),
  AUTH_ACCOUNT_DISABLED(401),
  FORBIDDEN(403),
  NOT_FOUND(404),
  CONFLICT(409),
  APPROVAL_ALREADY_DECIDED(409),
  AGENT_RUN_ACTIVE(409),
  RATE_LIMITED(429),
  AGENT_BUSY(429),
  INTERNAL_ERROR(500),
  LLM_UPSTREAM_ERROR(500);

  private final int httpStatus;

  ErrorCode(int httpStatus) {
    this.httpStatus = httpStatus;
  }

  public int httpStatus() {
    return httpStatus;
  }
}
