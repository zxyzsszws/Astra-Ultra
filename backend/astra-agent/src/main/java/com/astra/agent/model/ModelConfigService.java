package com.astra.agent.model;

import com.astra.agent.runtime.LlmClient;
import com.astra.agent.runtime.LlmConnection;
import com.astra.agent.runtime.LlmMessage;
import com.astra.agent.runtime.LlmRequest;
import com.astra.agent.runtime.LlmStreamEvent;
import com.astra.agent.support.AgentAccess;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.UserDirectoryQuery;
import java.net.URI;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Admin model configuration; API keys are encrypted at rest and only returned masked. */
@Service
public class ModelConfigService {
  private final ModelConfigRepository repository;
  private final ModelConfigCipher cipher;
  private final LlmClient llmClient;
  private final AuditService audit;
  private final UserDirectoryQuery users;
  private final Clock clock;

  public ModelConfigService(ModelConfigRepository repository, ModelConfigCipher cipher,
                            LlmClient llmClient, AuditService audit, UserDirectoryQuery users,
                            Clock clock) {
    this.repository = repository;
    this.cipher = cipher;
    this.llmClient = llmClient;
    this.audit = audit;
    this.users = users;
    this.clock = clock;
  }

  public record UpdateCommand(String baseUrl, String model, String apiKey, double temperature,
                              int maxTokens, int timeoutSeconds) {}

  public record TestCommand(String baseUrl, String model, String apiKey, Integer timeoutSeconds) {}

  public ModelConfigView get(CurrentUser actor) {
    AgentAccess.requireAdmin(actor);
    return view(actor, repository.findDefault());
  }

  public ModelConfigView update(CurrentUser actor, UpdateCommand command, String requestId) {
    AgentAccess.requireAdmin(actor);
    String baseUrl = validateBaseUrl(command.baseUrl());
    String model = validateModel(command.model());
    double temperature = validateTemperature(command.temperature());
    int maxTokens = validateMaxTokens(command.maxTokens());
    int timeout = validateTimeout(command.timeoutSeconds(), 600);
    OffsetDateTime now = OffsetDateTime.now(clock);
    Optional<ModelConfig> existing = repository.findDefault();
    String encrypted;
    boolean keyUpdated;
    if (command.apiKey() != null) {
      String key = validateApiKey(command.apiKey());
      encrypted = cipher.encrypt(key);
      keyUpdated = true;
    } else {
      if (existing.isEmpty() || existing.get().apiKeyEncrypted().isBlank()) {
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, "首次配置必须提供 API Key");
      }
      try {
        cipher.decrypt(existing.get().apiKeyEncrypted());
      } catch (RuntimeException ex) {
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, "原 API Key 不可用，请重新提供");
      }
      encrypted = existing.get().apiKeyEncrypted();
      keyUpdated = false;
    }
    ModelConfig saved = repository.save(new ModelConfig(
        existing.map(ModelConfig::id).orElse(0L), baseUrl, model, encrypted, temperature,
        maxTokens, timeout, actor.userId(), existing.map(ModelConfig::createdAt).orElse(now), now));
    String summary = "更新模型配置：model=" + model + "，API Key" + (keyUpdated ? "已更新" : "未修改");
    audit.append(actor, new AuditService.Entry(AuditAction.MODEL_CONFIG_UPDATED,
        AuditTarget.MODEL_CONFIG, saved.id(), "default", summary,
        AuditService.Result.SUCCESS, requestId));
    return view(actor, Optional.of(saved));
  }

  public ModelConfigTestResult test(CurrentUser actor, TestCommand command, String requestId) {
    AgentAccess.requireAdmin(actor);
    Optional<ModelConfig> existingOpt = repository.findDefault();
    ModelConfig saved = existingOpt.orElse(null);
    String baseUrl = command.baseUrl() == null || command.baseUrl().isBlank()
        ? saved == null ? "" : saved.baseUrl() : command.baseUrl();
    String model = command.model() == null || command.model().isBlank()
        ? saved == null ? "" : saved.model() : command.model();
    baseUrl = validateBaseUrl(baseUrl);
    model = validateModel(model);
    String apiKey;
    if (command.apiKey() != null && !command.apiKey().isEmpty()) {
      apiKey = validateApiKey(command.apiKey());
    } else if (saved != null && !saved.apiKeyEncrypted().isBlank()) {
      try {
        apiKey = cipher.decrypt(saved.apiKeyEncrypted());
      } catch (RuntimeException ex) {
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, "已保存的 API Key 不可用，请重新配置");
      }
    } else {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "未配置 API Key");
    }
    int fallbackTimeout = saved == null ? 30 : Math.max(1, Math.min(saved.timeoutSeconds(), 120));
    int timeout = command.timeoutSeconds() == null
        ? fallbackTimeout : validateTimeout(command.timeoutSeconds(), 120);
    LlmConnection connection = new LlmConnection(baseUrl, apiKey);
    LlmRequest request = new LlmRequest(model, List.of(LlmMessage.user("ping")),
        List.of(), 0, 8, timeout);
    long startedNanos = System.nanoTime();
    boolean success = false;
    try (LlmClient.LlmStream stream = llmClient.stream(connection, request)) {
      LlmStreamEvent event;
      while ((event = stream.nextEvent()) != null) {
        if (event instanceof LlmStreamEvent.Completed) {
          success = true;
          break;
        }
        if (event instanceof LlmStreamEvent.Failed) {
          success = false;
          break;
        }
      }
    } catch (RuntimeException ex) {
      success = false;
    }
    long latencyMs = Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    ModelConfigTestResult result = new ModelConfigTestResult(success,
        success ? "连接成功" : "连接失败：模型服务不可用", latencyMs);
    audit.append(actor, new AuditService.Entry(AuditAction.MODEL_CONFIG_TESTED,
        AuditTarget.MODEL_CONFIG, saved == null ? null : saved.id(), "default",
        "测试模型连通性：" + (success ? "成功" : "失败"),
        success ? AuditService.Result.SUCCESS : AuditService.Result.FAILED, requestId));
    return result;
  }

  /** Internal runtime load; never expose the returned key through HTTP responses or logs. */
  public RuntimeModelConfig loadRuntime() {
    ModelConfig config = repository.findDefault()
        .orElseThrow(() -> new BusinessException(ErrorCode.LLM_UPSTREAM_ERROR, "模型配置未完成"));
    if (config.baseUrl().isBlank() || config.model().isBlank() || config.apiKeyEncrypted().isBlank()) {
      throw new BusinessException(ErrorCode.LLM_UPSTREAM_ERROR, "模型配置未完成");
    }
    String apiKey;
    try {
      apiKey = cipher.decrypt(config.apiKeyEncrypted());
    } catch (RuntimeException ex) {
      throw new BusinessException(ErrorCode.LLM_UPSTREAM_ERROR, "模型配置密钥不可用，请管理员重新配置");
    }
    return new RuntimeModelConfig(config.baseUrl(), config.model(), apiKey, config.temperature(),
        config.maxTokens(), config.timeoutSeconds());
  }

  public ModelConfigView viewWithoutAuthForRuntime() {
    return view(null, repository.findDefault());
  }

  private ModelConfigView view(CurrentUser actor, Optional<ModelConfig> maybe) {
    if (maybe.isEmpty()) {
      return new ModelConfigView("", "", "", false, 0.3, 2048, 55,
          OffsetDateTime.now(clock), null);
    }
    ModelConfig config = maybe.get();
    String masked = "";
    boolean hasKey = false;
    if (!config.apiKeyEncrypted().isBlank()) {
      try {
        String plain = cipher.decrypt(config.apiKeyEncrypted());
        masked = ModelConfigCipher.mask(plain);
        hasKey = !plain.isEmpty();
      } catch (RuntimeException ex) {
        masked = "";
        hasKey = false;
      }
    }
    String updatedByName = resolveName(actor, config.updatedBy());
    return new ModelConfigView(config.baseUrl(), config.model(), masked, hasKey,
        config.temperature(), config.maxTokens(), config.timeoutSeconds(),
        config.updatedAt() == null ? OffsetDateTime.now(clock) : config.updatedAt(), updatedByName);
  }

  private String resolveName(CurrentUser actor, Long userId) {
    if (userId == null) {
      return null;
    }
    try {
      Map<Long, UserDirectoryQuery.User> found = users.findUsers(actor, Set.of(userId));
      UserDirectoryQuery.User user = found == null ? null : found.get(userId);
      return user == null ? null : user.name();
    } catch (RuntimeException ex) {
      return null;
    }
  }

  private static String validateBaseUrl(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "baseUrl 不能为空");
    }
    String value = raw.trim();
    if (value.length() > 255) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "baseUrl 不能超过 255 字符");
    }
    try {
      URI uri = URI.create(value);
      String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
      if (!(scheme.equals("http") || scheme.equals("https")) || uri.getHost() == null
          || uri.getHost().isBlank()) {
        throw new IllegalArgumentException();
      }
    } catch (IllegalArgumentException ex) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "baseUrl 必须为有效的 http/https 地址");
    }
    return value;
  }

  private static String validateModel(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "model 不能为空");
    }
    String value = raw.trim();
    if (value.length() > 100) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "model 不能超过 100 字符");
    }
    return value;
  }

  private static String validateApiKey(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "apiKey 不能为空");
    }
    if (raw.length() > 500) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "apiKey 不能超过 500 字符");
    }
    return raw.trim();
  }

  private static double validateTemperature(double value) {
    if (!Double.isFinite(value) || value < 0 || value > 2) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "temperature 必须在 0 到 2 之间");
    }
    return value;
  }

  private static int validateMaxTokens(int value) {
    if (value < 1 || value > 32768) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "maxTokens 必须在 1 到 32768 之间");
    }
    return value;
  }

  private static int validateTimeout(int value, int max) {
    if (value < 1 || value > max) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR,
          "timeoutSeconds 必须在 1 到 " + max + " 之间");
    }
    return value;
  }
}
