package com.astra.agent.approval;

import java.time.OffsetDateTime;
import java.util.Map;

/** Approval for one write tool call. {@code decision == null} means pending. */
public record ToolApproval(
    long id,
    long toolCallId,
    long userId,
    ApprovalDecision decision,
    OffsetDateTime decidedAt,
    OffsetDateTime expiresAt,
    String note,
    OffsetDateTime createdAt,
    Map<String, Object> approvedArguments) {
  public ToolApproval(long id, long toolCallId, long userId, ApprovalDecision decision,
                      OffsetDateTime decidedAt, OffsetDateTime expiresAt, String note,
                      OffsetDateTime createdAt) {
    this(id, toolCallId, userId, decision, decidedAt, expiresAt, note, createdAt, null);
  }

  public ToolApproval {
    if (expiresAt == null) {
      throw new IllegalArgumentException("expiresAt is required");
    }
    note = note == null ? "" : note;
  }

  public boolean pending() {
    return decision == null;
  }

  public ToolApproval decided(ApprovalDecision value, OffsetDateTime now, String text,
                              Map<String, Object> args) {
    return new ToolApproval(id, toolCallId, userId, value, now, expiresAt, text, createdAt, args);
  }
}
