package com.astra.agent.approval;

import java.time.OffsetDateTime;

/** Approval for one write tool call. {@code decision == null} means pending. */
public record ToolApproval(
    long id,
    long toolCallId,
    long userId,
    ApprovalDecision decision,
    OffsetDateTime decidedAt,
    OffsetDateTime expiresAt,
    String note,
    OffsetDateTime createdAt) {
  public ToolApproval {
    if (expiresAt == null) {
      throw new IllegalArgumentException("expiresAt is required");
    }
    note = note == null ? "" : note;
  }

  public boolean pending() {
    return decision == null;
  }

  public ToolApproval decided(ApprovalDecision value, OffsetDateTime now, String text) {
    return new ToolApproval(id, toolCallId, userId, value, now, expiresAt, text, createdAt);
  }
}
