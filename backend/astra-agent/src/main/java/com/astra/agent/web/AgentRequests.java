package com.astra.agent.web;

import com.astra.agent.session.AgentContextRef;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.hibernate.validator.constraints.CodePointLength;

/** Request DTOs whose JSON shape follows docs/openapi.yaml. */
public final class AgentRequests {
  private AgentRequests() {}

  public record CreateAgentSessionRequest(
      @Size(max = 200) String title,
      @Size(max = 20) List<@NotNull AgentContextRef> contextRefs) {}

  // A setter runs only for a present property. A record creator treats absence as null.
  public static final class CreateAgentRunRequest {
    @NotBlank @Size(max = 500) @JsonSetter private String content;
    @Size(max = 20) @JsonSetter(nulls = Nulls.FAIL)
    private List<@NotNull AgentContextRef> contextRefs;
    @JsonSetter private Long skillId;

    public CreateAgentRunRequest() {}

    public CreateAgentRunRequest(String content, List<AgentContextRef> contextRefs, Long skillId) {
      this.content = content;
      this.contextRefs = contextRefs;
      this.skillId = skillId;
    }

    public String content() { return content; }
    public List<AgentContextRef> contextRefs() { return contextRefs; }
    public Long skillId() { return skillId; }
  }

  public record RejectApprovalRequest(@Size(max = 500) String note) {}

  public record SkillUpsertRequest(
      @NotBlank @CodePointLength(max = 80) String name,
      @CodePointLength(max = 500) String description,
      @NotBlank @CodePointLength(max = 10000) String promptTemplate,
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
