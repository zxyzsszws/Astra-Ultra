package com.astra.agent.view;

import com.astra.agent.approval.ApprovalDecision;
import com.astra.agent.run.AgentTraceEvent;
import com.astra.agent.run.ToolCallStatus;
import com.astra.agent.session.AgentContextRef;
import com.astra.agent.session.AgentRunStatus;
import com.astra.agent.session.MessageRole;
import com.astra.agent.tool.ToolName;
import java.time.OffsetDateTime;
import java.util.List;

/** Response DTOs whose JSON shape follows docs/openapi.yaml. */
public final class AgentViews {
  private AgentViews() {}

  public record Session(long id, String title, List<AgentContextRef> contextRefs,
                        OffsetDateTime createdAt, OffsetDateTime updatedAt) {}

  public record Message(long id, long sessionId, MessageRole role, String content, Long runId,
                        List<AgentContextRef> contextRefs, OffsetDateTime createdAt) {}

  public record RunSummary(long id, long sessionId, AgentRunStatus status, Long skillId,
                           OffsetDateTime startedAt, OffsetDateTime endedAt, String errorCode,
                           String errorMessage) {}

  public record ToolCall(long id, ToolName toolName, ToolCallStatus status, boolean readOnly,
                         String argumentsSummary, String resultSummary, Long approvalId,
                         OffsetDateTime expiresAt, OffsetDateTime startedAt,
                         OffsetDateTime endedAt, List<String> changedFields) {}

  public record PendingApproval(long approvalId, long toolCallId, ToolName toolName,
                                OffsetDateTime expiresAt, java.util.Map<String, Object> proposed,
                                List<String> missingFields) {}

  public record RunDetail(RunSummary run, List<AgentTraceEvent> traceEvents,
                          List<ToolCall> toolCalls) {}

  public record SessionDetail(Session session, List<Message> messages, List<RunSummary> runs,
                              Long nextBeforeMessageId) {}

  public record RunCreated(long runId, long userMessageId, long sessionId) {}

  public record ApprovalResult(long approvalId, long toolCallId, ApprovalDecision decision,
                               ToolCallStatus toolStatus, OffsetDateTime decidedAt,
                               OffsetDateTime expiresAt, String message) {}
}
