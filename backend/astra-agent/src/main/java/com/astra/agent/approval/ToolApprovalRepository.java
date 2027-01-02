package com.astra.agent.approval;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface ToolApprovalRepository {
  ToolApproval insert(ToolApproval approval);

  Optional<ToolApproval> findById(long id);

  Optional<ToolApproval> findByToolCallId(long toolCallId);

  /** Atomic single-decision update; returns false when already decided. */
  default boolean decideIfPending(long id, ApprovalDecision decision, OffsetDateTime decidedAt, String note) {
    return decideIfPending(id, decision, decidedAt, note, null);
  }

  boolean decideIfPending(long id, ApprovalDecision decision, OffsetDateTime decidedAt,
                          String note, java.util.Map<String, Object> approved);

  Optional<ToolApproval> lock(long id);

  List<ToolApproval> findPendingExpired(OffsetDateTime now);

  void deleteByRunId(long runId);
}
