package com.astra.agent.web;

import com.astra.agent.session.AgentContextRef;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Request DTOs whose JSON shape follows docs/openapi.yaml. */
public final class AgentRequests {
  private AgentRequests() {}

  public record CreateAgentSessionRequest(
      @Size(max = 200) String title,
      List<AgentContextRef> contextRefs) {}

  public record CreateAgentRunRequest(
      @NotBlank @Size(max = 500) String content,
      List<AgentContextRef> contextRefs,
      Long skillId) {}

  public record RejectApprovalRequest(@Size(max = 500) String note) {}

  public record SkillUpsertRequest(
      @NotBlank @Size(max = 80) String name,
      @Size(max = 500) String description,
      @NotBlank @Size(max = 10000) String promptTemplate,
      @NotNull List<String> allowedTools,
      @NotNull Boolean enabled) {}

  public record SkillEnabledRequest(@NotNull Boolean enabled) {}

  public record ModelConfigUpdateRequest(
      @NotBlank @Size(max = 255) String baseUrl,
      @NotBlank @Size(max = 100) String model,
      @Size(max = 500) String apiKey,
      @NotNull @DecimalMin("0.0") @DecimalMax("2.0") Double temperature,
      @NotNull @Min(1) @Max(32768) Integer maxTokens,
      @NotNull @Min(1) @Max(600) Integer timeoutSeconds) {}

  public record ModelConfigTestRequest(
      @Size(max = 255) String baseUrl,
      @Size(max = 100) String model,
      @Size(max = 500) String apiKey,
      @Min(1) @Max(120) Integer timeoutSeconds) {}
}
