package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.agent.model.ModelConfigCipher;
import com.astra.agent.model.ModelConfigService;
import com.astra.agent.model.ModelConfigTestResult;
import com.astra.agent.model.ModelConfigView;
import com.astra.agent.model.RuntimeModelConfig;
import com.astra.agent.skill.SkillView;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Admin Skill/model configuration, encryption/masking, connectivity test and audit coverage. */
class AgentAdminTest {
  private static AgentTestHarness withAdmin() {
    AgentTestHarness h = new AgentTestHarness();
    return h;
  }

  @Test
  void skillCrudValidatesWhitelistUniquenessAndRecordsAudit() {
    AgentTestHarness h = withAdmin();
    CurrentUser admin = h.admin();

    // Non-admin business user cannot access admin Skill management.
    assertThatThrownBy(() -> h.skillService.list(h.core.requireCurrent()))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.skillService.create(h.core.requireCurrent(), "x", "", "p",
        List.of("analyze_event"), true, "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));

    SkillView created = h.skillService.create(admin, "  事件分析  ", " 说明 ",
        "请分析事件", List.of("analyze_event", "draft_reply"), true, "req_skill_create");
    assertThat(created.id()).isPositive();
    assertThat(created.name()).isEqualTo("事件分析");
    assertThat(created.description()).isEqualTo("说明");
    assertThat(created.promptTemplate()).isEqualTo("请分析事件");
    assertThat(created.allowedTools()).extracting(Enum::name)
        .containsExactly("ANALYZE_EVENT", "DRAFT_REPLY");
    assertThat(created.enabled()).isTrue();
    assertThat(created.createdBy().id()).isEqualTo(AgentTestHarness.USER_ADMIN);
    assertThat(created.createdBy().name()).isEqualTo("系统管理员");
    assertThat(h.audits(AuditAction.SKILL_CREATED)).hasSize(1);
    assertThat(h.skillService.list(admin)).hasSize(1);

    // Duplicate name, unknown tool, duplicate tools and missing enabled are rejected.
    assertThatThrownBy(() -> h.skillService.create(admin, "事件分析", "", "p",
        List.of("analyze_event"), true, "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.CONFLICT));
    assertThatThrownBy(() -> h.skillService.create(admin, "非法工具", "", "p",
        List.of("unknown_tool"), true, "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.skillService.create(admin, "重复工具", "", "p",
        List.of("analyze_event", "analyze_event"), true, "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.skillService.create(admin, "缺状态", "", "p",
        List.of("analyze_event"), null, "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.skillService.create(admin, " ", "", "p",
        List.of("analyze_event"), true, "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.skillService.create(admin, "空提示词", "", " ",
        List.of("analyze_event"), true, "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    // Empty allowedTools is valid per OpenAPI (minItems: 0).
    SkillView emptyTools = h.skillService.create(admin, "空工具", "", "只用已有上下文回答",
        List.of(), true, "r");
    assertThat(emptyTools.allowedTools()).isEmpty();

    SkillView other = h.skillService.create(admin, "另一个", "", "p",
        List.of("summarize_conversation"), true, "r");
    SkillView updated = h.skillService.update(admin, created.id(), "事件分析 v2", "新说明",
        "新提示词", List.of("create_task", "analyze_event"), false, "req_update");
    assertThat(updated.name()).isEqualTo("事件分析 v2");
    assertThat(updated.allowedTools()).extracting(Enum::name)
        .containsExactly("CREATE_TASK", "ANALYZE_EVENT");
    assertThat(updated.enabled()).isFalse();
    assertThat(updated.createdBy().id()).isEqualTo(AgentTestHarness.USER_ADMIN);
    assertThat(updated.updatedAt()).isAfterOrEqualTo(created.updatedAt());
    assertThat(h.audits(AuditAction.SKILL_UPDATED)).hasSize(1);
    // Renaming to an existing different skill conflicts; keeping own name is allowed.
    assertThatThrownBy(() -> h.skillService.update(admin, created.id(), "另一个", "", "p",
        List.of("analyze_event"), true, "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.CONFLICT));
    assertThat(h.skillService.update(admin, created.id(), "事件分析 v2", "", "p",
        List.of("analyze_event"), true, "r").name()).isEqualTo("事件分析 v2");
    assertThat(other.id()).isNotEqualTo(created.id());

    SkillView toggled = h.skillService.toggle(admin, created.id(), false, "req_toggle_off");
    assertThat(toggled.enabled()).isFalse();
    assertThat(h.audits(AuditAction.SKILL_TOGGLED)).hasSize(1);
    assertThatThrownBy(() -> h.skillService.requireUsable(created.id()))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    SkillView toggledOn = h.skillService.toggle(admin, created.id(), true, "req_toggle_on");
    assertThat(toggledOn.enabled()).isTrue();
    assertThat(h.skillService.requireUsable(created.id()).enabled()).isTrue();

    assertThatThrownBy(() -> h.skillService.toggle(admin, 999L, true, "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.NOT_FOUND));
    assertThatThrownBy(() -> h.skillService.toggle(admin, created.id(), null, "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThat(h.skillService.list(admin)).hasSize(3);
  }

  @Test
  void modelConfigGetNeverReturnsPlainKeyAndUpdatePreservesOrReplacesKey() {
    AgentTestHarness h = new AgentTestHarness();
    CurrentUser admin = h.admin();

    assertThatThrownBy(() -> h.modelConfigService.get(h.core.requireCurrent()))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));

    ModelConfigView initial = h.modelConfigService.get(admin);
    assertThat(initial.baseUrl()).isEqualTo("https://api.example.test/v1");
    assertThat(initial.model()).isEqualTo("stub-model");
    assertThat(initial.apiKeyMasked()).isEqualTo("sk-****abcd");
    assertThat(initial.hasApiKey()).isTrue();
    assertThat(initial.temperature()).isEqualTo(0.3);
    assertThat(initial.maxTokens()).isEqualTo(2048);
    assertThat(initial.timeoutSeconds()).isEqualTo(55);
    assertThat(initial.updatedByName()).isEqualTo("系统管理员");
    assertThat(h.json.valueToTree(initial).toString())
        .doesNotContain(AgentTestHarness.API_KEY).doesNotContain("1234567890");
    assertThat(h.json.valueToTree(initial).toString()).doesNotContain("apiKey\"");

    String cipherBefore = h.modelConfigs.findDefault().orElseThrow().apiKeyEncrypted();
    assertThat(cipherBefore).startsWith("v1:").doesNotContain(AgentTestHarness.API_KEY);
    assertThat(h.cipher.decrypt(cipherBefore)).isEqualTo(AgentTestHarness.API_KEY);

    // Omitting apiKey preserves the encrypted value and underlying key.
    h.clock.advanceMinutes(5);
    ModelConfigView updated = h.modelConfigService.update(admin,
        new ModelConfigService.UpdateCommand("https://api.example.test/v2", "stub-model-2",
            null, 0.7, 4096, 80), "req_model_update");
    assertThat(updated.baseUrl()).isEqualTo("https://api.example.test/v2");
    assertThat(updated.model()).isEqualTo("stub-model-2");
    assertThat(updated.apiKeyMasked()).isEqualTo("sk-****abcd");
    assertThat(updated.hasApiKey()).isTrue();
    assertThat(updated.temperature()).isEqualTo(0.7);
    assertThat(updated.maxTokens()).isEqualTo(4096);
    assertThat(updated.timeoutSeconds()).isEqualTo(80);
    assertThat(updated.updatedByName()).isEqualTo("系统管理员");
    assertThat(h.modelConfigs.findDefault().orElseThrow().apiKeyEncrypted()).isEqualTo(cipherBefore);
    assertThat(h.audits(AuditAction.MODEL_CONFIG_UPDATED)).hasSize(1);
    assertThat(h.audits(AuditAction.MODEL_CONFIG_UPDATED).get(0).entry().summary())
        .contains("stub-model-2").contains("API Key未修改")
        .doesNotContain(AgentTestHarness.API_KEY);
    assertThat(h.json.valueToTree(updated).toString()).doesNotContain(AgentTestHarness.API_KEY);

    // Replacing the key encrypts the new value and masks all but the last 4 chars.
    String newKey = "sk-new-secret-key-9876wxyz";
    ModelConfigView replaced = h.modelConfigService.update(admin,
        new ModelConfigService.UpdateCommand("https://api.example.test/v2", "stub-model-2",
            newKey, 0.7, 4096, 80), "req_model_key");
    assertThat(replaced.apiKeyMasked()).isEqualTo("sk-****wxyz");
    assertThat(replaced.hasApiKey()).isTrue();
    String cipherAfter = h.modelConfigs.findDefault().orElseThrow().apiKeyEncrypted();
    assertThat(cipherAfter).isNotEqualTo(cipherBefore).startsWith("v1:")
        .doesNotContain(newKey).doesNotContain("9876");
    assertThat(h.cipher.decrypt(cipherAfter)).isEqualTo(newKey);
    assertThat(h.audits(AuditAction.MODEL_CONFIG_UPDATED).get(1).entry().summary())
        .contains("API Key已更新").doesNotContain(newKey).doesNotContain("wxyz");
    assertThat(h.json.valueToTree(replaced).toString()).doesNotContain(newKey);

    RuntimeModelConfig runtime = h.modelConfigService.loadRuntime();
    assertThat(runtime.baseUrl()).isEqualTo("https://api.example.test/v2");
    assertThat(runtime.model()).isEqualTo("stub-model-2");
    assertThat(runtime.apiKey()).isEqualTo(newKey);
    assertThat(runtime.toString()).doesNotContain(newKey);
  }

  @Test
  void firstModelConfigRequiresApiKeyAndValidatesAllRanges() {
    AgentTestHarness h = new AgentTestHarness();
    CurrentUser admin = h.admin();
    h.modelConfigs.clear();

    ModelConfigView empty = h.modelConfigService.get(admin);
    assertThat(empty.baseUrl()).isEmpty();
    assertThat(empty.model()).isEmpty();
    assertThat(empty.apiKeyMasked()).isEmpty();
    assertThat(empty.hasApiKey()).isFalse();
    assertThat(empty.temperature()).isEqualTo(0.3);
    assertThat(empty.maxTokens()).isEqualTo(2048);
    assertThat(empty.timeoutSeconds()).isEqualTo(55);
    assertThat(empty.updatedByName()).isNull();

    assertThatThrownBy(() -> h.modelConfigService.update(admin,
        new ModelConfigService.UpdateCommand("https://api.example.test/v1", "m", null,
            0.3, 100, 30), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.modelConfigService.test(admin,
        new ModelConfigService.TestCommand(null, null, null, null), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));

    ModelConfigView created = h.modelConfigService.update(admin,
        new ModelConfigService.UpdateCommand("http://localhost:8080/v1", "m", "plainkey1234",
            0.0, 1, 1), "req_first");
    assertThat(created.hasApiKey()).isTrue();
    assertThat(created.apiKeyMasked()).isEqualTo("p****1234");
    assertThat(created.temperature()).isZero();
    assertThat(created.maxTokens()).isEqualTo(1);
    assertThat(created.timeoutSeconds()).isEqualTo(1);

    List<ModelConfigService.UpdateCommand> invalid = List.of(
        new ModelConfigService.UpdateCommand("ftp://api.example.test", "m", "k", 0.3, 10, 10),
        new ModelConfigService.UpdateCommand("not a uri", "m", "k", 0.3, 10, 10),
        new ModelConfigService.UpdateCommand("https://api.example.test", " ", "k", 0.3, 10, 10),
        new ModelConfigService.UpdateCommand("https://api.example.test", "m", " ", 0.3, 10, 10),
        new ModelConfigService.UpdateCommand("https://api.example.test", "m", "k", -0.1, 10, 10),
        new ModelConfigService.UpdateCommand("https://api.example.test", "m", "k", 2.1, 10, 10),
        new ModelConfigService.UpdateCommand("https://api.example.test", "m", "k", 0.3, 0, 10),
        new ModelConfigService.UpdateCommand("https://api.example.test", "m", "k", 0.3, 32769, 10),
        new ModelConfigService.UpdateCommand("https://api.example.test", "m", "k", 0.3, 10, 0),
        new ModelConfigService.UpdateCommand("https://api.example.test", "m", "k", 0.3, 10, 601));
    for (ModelConfigService.UpdateCommand command : invalid) {
      assertThatThrownBy(() -> h.modelConfigService.update(admin, command, "r"))
          .as("command %s", command)
          .isInstanceOfSatisfying(BusinessException.class,
              ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    }
    assertThatThrownBy(() -> h.modelConfigService.update(admin,
        new ModelConfigService.UpdateCommand("https://api.example.test", "x".repeat(101), "k",
            0.3, 10, 10), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.modelConfigService.update(admin,
        new ModelConfigService.UpdateCommand("https://api.example.test/" + "x".repeat(240),
            "m", "k", 0.3, 10, 10), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  void connectivityTestUsesSavedOrTemporarySettingsWithoutPersisting() {
    AgentTestHarness h = new AgentTestHarness();
    CurrentUser admin = h.admin();

    // Success with the saved config.
    h.llm.enqueueText("pong");
    ModelConfigTestResult ok = h.modelConfigService.test(admin,
        new ModelConfigService.TestCommand(null, null, null, null), "req_test_ok");
    assertThat(ok.success()).isTrue();
    assertThat(ok.message()).isEqualTo("连接成功");
    assertThat(ok.latencyMs()).isNotNull().isGreaterThanOrEqualTo(0);
    assertThat(h.llm.requests.get(0).model()).isEqualTo("stub-model");
    assertThat(h.llm.requests.get(0).messages()).extracting(m -> m.role().name())
        .containsExactly("USER");
    assertThat(h.llm.requests.get(0).messages().get(0).content()).isEqualTo("ping");
    assertThat(h.llm.requests.get(0).tools()).isEmpty();
    assertThat(h.llm.requests.get(0).maxTokens()).isEqualTo(8);
    assertThat(h.llm.connections.get(0).apiKey()).isEqualTo(AgentTestHarness.API_KEY);
    assertThat(h.audits(AuditAction.MODEL_CONFIG_TESTED)).hasSize(1);
    assertThat(h.audits(AuditAction.MODEL_CONFIG_TESTED).get(0).entry().result())
        .isEqualTo(AuditService.Result.SUCCESS);

    // Temporary override values are used for the test only and do not overwrite saved config.
    String savedBase = h.modelConfigs.findDefault().orElseThrow().baseUrl();
    String savedModel = h.modelConfigs.findDefault().orElseThrow().model();
    String tempKey = "sk-temp-key-5555zzzz";
    h.llm.enqueueFailure("LLM_UPSTREAM_ERROR", "upstream down", false);
    ModelConfigTestResult failed = h.modelConfigService.test(admin,
        new ModelConfigService.TestCommand("https://temp.example.test/v1", "temp-model",
            tempKey, 5), "req_test_fail");
    assertThat(failed.success()).isFalse();
    assertThat(failed.message()).isEqualTo("连接失败：模型服务不可用");
    assertThat(h.llm.requests.get(1).model()).isEqualTo("temp-model");
    assertThat(h.llm.connections.get(1).baseUrl()).isEqualTo("https://temp.example.test/v1");
    assertThat(h.llm.connections.get(1).apiKey()).isEqualTo(tempKey);
    assertThat(h.llm.requests.get(1).timeoutSeconds()).isEqualTo(5);
    assertThat(h.modelConfigs.findDefault().orElseThrow().baseUrl()).isEqualTo(savedBase);
    assertThat(h.modelConfigs.findDefault().orElseThrow().model()).isEqualTo(savedModel);
    assertThat(h.audits(AuditAction.MODEL_CONFIG_TESTED)).hasSize(2);
    assertThat(h.audits(AuditAction.MODEL_CONFIG_TESTED).get(1).entry().result())
        .isEqualTo(AuditService.Result.FAILED);
    assertThat(h.audits(AuditAction.MODEL_CONFIG_TESTED).get(1).entry().summary())
        .doesNotContain(tempKey).doesNotContain(AgentTestHarness.API_KEY);

    // Runtime exception from the client is reported as a failed test, not a 500.
    h.llm.enqueueException(new IllegalStateException("socket reset"));
    ModelConfigTestResult crashed = h.modelConfigService.test(admin,
        new ModelConfigService.TestCommand(null, null, null, null), "req_test_err");
    assertThat(crashed.success()).isFalse();
    assertThat(crashed.message()).isEqualTo("连接失败：模型服务不可用");

    // Non-admin and invalid timeout are rejected.
    assertThatThrownBy(() -> h.modelConfigService.test(h.core.requireCurrent(),
        new ModelConfigService.TestCommand(null, null, null, null), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> h.modelConfigService.test(admin,
        new ModelConfigService.TestCommand(null, null, null, 121), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThatThrownBy(() -> h.modelConfigService.test(admin,
        new ModelConfigService.TestCommand("ftp://bad", null, null, null), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThat(h.llm.callCount()).isEqualTo(3);
    for (AgentTestHarness.AuditRecord audit : h.core.audits) {
      assertThat(audit.entry().summary()).doesNotContain(AgentTestHarness.API_KEY)
          .doesNotContain(tempKey).doesNotContain("zzzz");
    }
  }

  @Test
  void corruptedCiphertextIsNeverExposedAndFailsRuntimeSafely() {
    AgentTestHarness h = new AgentTestHarness();
    CurrentUser admin = h.admin();
    var current = h.modelConfigs.findDefault().orElseThrow();
    h.modelConfigs.save(new com.astra.agent.model.ModelConfig(current.id(), current.baseUrl(),
        current.model(), "v1:not-valid-ciphertext", current.temperature(), current.maxTokens(),
        current.timeoutSeconds(), current.updatedBy(), current.createdAt(), current.updatedAt()));

    ModelConfigView view = h.modelConfigService.get(admin);
    assertThat(view.hasApiKey()).isFalse();
    assertThat(view.apiKeyMasked()).isEmpty();
    assertThatThrownBy(() -> h.modelConfigService.loadRuntime())
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.LLM_UPSTREAM_ERROR));
    assertThatThrownBy(() -> h.modelConfigService.test(admin,
        new ModelConfigService.TestCommand(null, null, null, null), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    // Updating without a key refuses to keep an undecryptable key.
    assertThatThrownBy(() -> h.modelConfigService.update(admin,
        new ModelConfigService.UpdateCommand(current.baseUrl(), current.model(), null,
            0.3, 100, 30), "r"))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    // Providing a fresh key repairs the config.
    ModelConfigView repaired = h.modelConfigService.update(admin,
        new ModelConfigService.UpdateCommand(current.baseUrl(), current.model(), "sk-repaired-1111aaaa",
            0.3, 100, 30), "r");
    assertThat(repaired.hasApiKey()).isTrue();
    assertThat(repaired.apiKeyMasked()).isEqualTo("sk-****aaaa");
    assertThat(h.modelConfigService.loadRuntime().apiKey()).isEqualTo("sk-repaired-1111aaaa");
  }

  @Test
  void cipherRoundTripMaskingAndKeyDerivation() {
    ModelConfigCipher cipher = new ModelConfigCipher("unit-test-secret");
    String plain = "sk-1234567890abcdef";
    String first = cipher.encrypt(plain);
    String second = cipher.encrypt(plain);
    assertThat(first).startsWith("v1:").isNotEqualTo(second).doesNotContain(plain);
    assertThat(cipher.decrypt(first)).isEqualTo(plain);
    assertThat(cipher.decrypt(second)).isEqualTo(plain);
    assertThat(new ModelConfigCipher("unit-test-secret").decrypt(first)).isEqualTo(plain);
    assertThatThrownBy(() -> new ModelConfigCipher("another-secret").decrypt(first))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> cipher.decrypt("plain-text")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> cipher.decrypt("v1:")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> cipher.encrypt("")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ModelConfigCipher(" ")).isInstanceOf(IllegalStateException.class);

    // A Base64-encoded 32-byte secret is used directly as a valid AES-256 key.
    String base64Secret = java.util.Base64.getEncoder().encodeToString(new byte[32]);
    ModelConfigCipher base64Cipher = new ModelConfigCipher(base64Secret);
    assertThat(base64Cipher.decrypt(base64Cipher.encrypt(plain))).isEqualTo(plain);

    assertThat(ModelConfigCipher.mask("sk-1234567890abcd")).isEqualTo("sk-****abcd");
    assertThat(ModelConfigCipher.mask("plainkey1234")).isEqualTo("p****1234");
    assertThat(ModelConfigCipher.mask("abcd")).isEqualTo("****");
    assertThat(ModelConfigCipher.mask("abc")).isEqualTo("****");
    assertThat(ModelConfigCipher.mask("")).isEmpty();
    assertThat(ModelConfigCipher.mask(null)).isEmpty();
  }

  @Test
  void adminControllerMapsRequestsAndReturnsMaskedViews() {
    AgentTestHarness h = new AgentTestHarness();
    h.core.switchTo(AgentTestHarness.USER_ADMIN);
    var req = new org.springframework.mock.web.MockHttpServletRequest();
    req.setAttribute("requestId", "req_http_1");

    var created = h.adminController.createSkill(
        new com.astra.agent.web.AgentRequests.SkillUpsertRequest("HTTP 技能", "desc", "prompt",
            List.of("analyze_event"), true), req);
    assertThat(created.code()).isEqualTo("OK");
    assertThat(created.requestId()).isEqualTo("req_http_1");
    long skillId = created.data().id();
    assertThat(h.adminController.listSkills(req).data()).hasSize(1);
    assertThat(h.adminController.updateSkill(skillId,
        new com.astra.agent.web.AgentRequests.SkillUpsertRequest("HTTP 技能 2", "d", "p2",
            List.of("draft_reply"), false), req).data().name()).isEqualTo("HTTP 技能 2");
    assertThat(h.adminController.toggleSkill(skillId,
        new com.astra.agent.web.AgentRequests.SkillEnabledRequest(true), req).data().enabled())
        .isTrue();

    assertThat(h.adminController.getModelConfig(req).data().apiKeyMasked())
        .isEqualTo("sk-****abcd");
    Map<String, Object> serialized = h.json.convertValue(
        h.adminController.getModelConfig(req).data(), Map.class);
    assertThat(serialized).containsKeys("baseUrl", "model", "apiKeyMasked", "hasApiKey",
        "temperature", "maxTokens", "timeoutSeconds", "updatedAt");
    assertThat(String.valueOf(serialized)).doesNotContain(AgentTestHarness.API_KEY);

    var updated = h.adminController.updateModelConfig(
        new com.astra.agent.web.AgentRequests.ModelConfigUpdateRequest(
            "https://api.example.test/v9", "http-model", null, 0.4, 512, 42), req);
    assertThat(updated.data().model()).isEqualTo("http-model");
    assertThat(updated.data().apiKeyMasked()).isEqualTo("sk-****abcd");

    // Missing required numeric fields are validated before building the command.
    assertThatThrownBy(() -> h.adminController.updateModelConfig(
        new com.astra.agent.web.AgentRequests.ModelConfigUpdateRequest(
            "https://api.example.test/v9", "http-model", null, null, 512, 42), req))
        .isInstanceOfSatisfying(BusinessException.class,
            ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));

    h.llm.enqueueText("pong");
    var testResult = h.adminController.testModelConfig(null, req);
    assertThat(testResult.data().success()).isTrue();
    h.llm.enqueueText("pong");
    var customTest = h.adminController.testModelConfig(
        new com.astra.agent.web.AgentRequests.ModelConfigTestRequest(
            "https://temp.example.test/v1", "temp", "sk-temp-9999zzzz", 9), req);
    assertThat(customTest.data().success()).isTrue();
    assertThat(h.llm.requests.get(1).model()).isEqualTo("temp");
    assertThat(h.llm.connections.get(1).apiKey()).isEqualTo("sk-temp-9999zzzz");
  }
}
