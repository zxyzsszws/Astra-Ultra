package com.astra.agent.web;

import com.astra.agent.model.ModelConfigService;
import com.astra.agent.model.ModelConfigTestResult;
import com.astra.agent.model.ModelConfigView;
import com.astra.agent.skill.SkillAdminService;
import com.astra.agent.skill.SkillView;
import com.astra.common.api.ApiResponse;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.CurrentUserProvider;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** System-admin endpoints for Skill and model configuration management. */
@RestController
@RequestMapping("/api/admin")
public class AgentAdminController {
  private final CurrentUserProvider currentUsers;
  private final SkillAdminService skills;
  private final ModelConfigService modelConfig;

  public AgentAdminController(CurrentUserProvider currentUsers, SkillAdminService skills,
                              ModelConfigService modelConfig) {
    this.currentUsers = currentUsers;
    this.skills = skills;
    this.modelConfig = modelConfig;
  }

  @GetMapping("/skills")
  public ApiResponse<List<SkillView>> listSkills(HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(requestId(request), skills.list(actor));
  }

  @PostMapping("/skills")
  public ApiResponse<SkillView> createSkill(
      @Valid @RequestBody AgentRequests.SkillUpsertRequest body, HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    SkillView created = skills.create(actor, body.name(), body.description(),
        body.promptTemplate(), body.allowedTools(), body.enabled(), requestId(request));
    return ApiResponse.ok(requestId(request), created);
  }

  @PutMapping("/skills/{skillId}")
  public ApiResponse<SkillView> updateSkill(
      @PathVariable long skillId,
      @Valid @RequestBody AgentRequests.SkillUpsertRequest body, HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    SkillView updated = skills.update(actor, skillId, body.name(), body.description(),
        body.promptTemplate(), body.allowedTools(), body.enabled(), requestId(request));
    return ApiResponse.ok(requestId(request), updated);
  }

  @PatchMapping("/skills/{skillId}/enabled")
  public ApiResponse<SkillView> toggleSkill(
      @PathVariable long skillId,
      @Valid @RequestBody AgentRequests.SkillEnabledRequest body, HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(requestId(request),
        skills.toggle(actor, skillId, body.enabled(), requestId(request)));
  }

  @GetMapping("/model-config")
  public ApiResponse<ModelConfigView> getModelConfig(HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    return ApiResponse.ok(requestId(request), modelConfig.get(actor));
  }

  @PutMapping("/model-config")
  public ApiResponse<ModelConfigView> updateModelConfig(
      @Valid @RequestBody AgentRequests.ModelConfigUpdateRequest body,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    if (body.temperature() == null || body.maxTokens() == null
        || body.timeoutSeconds() == null) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "模型配置参数不完整");
    }
    ModelConfigView updated = modelConfig.update(actor, new ModelConfigService.UpdateCommand(
        body.baseUrl(), body.model(), body.apiKey(), body.temperature(), body.maxTokens(),
        body.timeoutSeconds()), requestId(request));
    return ApiResponse.ok(requestId(request), updated);
  }

  @PostMapping("/model-config/test")
  public ApiResponse<ModelConfigTestResult> testModelConfig(
      @Valid @RequestBody(required = false) AgentRequests.ModelConfigTestRequest body,
      HttpServletRequest request) {
    CurrentUser actor = currentUsers.requireCurrent();
    ModelConfigService.TestCommand command = body == null
        ? new ModelConfigService.TestCommand(null, null, null, null)
        : new ModelConfigService.TestCommand(body.baseUrl(), body.model(), body.apiKey(),
            body.timeoutSeconds());
    return ApiResponse.ok(requestId(request), modelConfig.test(actor, command, requestId(request)));
  }

  private static String requestId(HttpServletRequest request) {
    Object value = request == null ? null : request.getAttribute("requestId");
    return value == null ? "" : String.valueOf(value);
  }
}
