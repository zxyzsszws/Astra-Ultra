package com.astra.agent.model;

import com.astra.agent.support.AgentTime;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class ModelConfigRepositoryImpl implements ModelConfigRepository {
  private static final String DEFAULT_KEY = "default";

  private final ModelConfigMapper mapper;

  public ModelConfigRepositoryImpl(ModelConfigMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public Optional<ModelConfig> findDefault() {
    return Optional.ofNullable(mapper.selectOne(Wrappers.<ModelConfigEntity>lambdaQuery()
        .eq(ModelConfigEntity::getConfigKey, DEFAULT_KEY)
        .last("LIMIT 1"))).map(this::toDomain);
  }

  @Override
  public ModelConfig save(ModelConfig config) {
    ModelConfigEntity existing = mapper.selectOne(Wrappers.<ModelConfigEntity>lambdaQuery()
        .eq(ModelConfigEntity::getConfigKey, DEFAULT_KEY)
        .last("LIMIT 1"));
    ModelConfigEntity e = existing == null ? new ModelConfigEntity() : existing;
    e.setConfigKey(DEFAULT_KEY);
    e.setBaseUrl(config.baseUrl());
    e.setModel(config.model());
    e.setApiKeyEncrypted(config.apiKeyEncrypted());
    e.setTemperature(BigDecimal.valueOf(config.temperature()).setScale(2, RoundingMode.HALF_UP));
    e.setMaxTokens(config.maxTokens());
    e.setTimeoutSeconds(config.timeoutSeconds());
    e.setUpdatedBy(config.updatedBy());
    e.setCreatedAt(AgentTime.toLocal(config.createdAt()));
    e.setUpdatedAt(AgentTime.toLocal(config.updatedAt()));
    if (existing == null) {
      mapper.insert(e);
    } else {
      mapper.updateById(e);
    }
    return new ModelConfig(e.getId(), config.baseUrl(), config.model(), config.apiKeyEncrypted(),
        config.temperature(), config.maxTokens(), config.timeoutSeconds(), config.updatedBy(),
        AgentTime.toOffset(e.getCreatedAt()), AgentTime.toOffset(e.getUpdatedAt()));
  }

  private ModelConfig toDomain(ModelConfigEntity e) {
    return new ModelConfig(e.getId(), e.getBaseUrl(), e.getModel(),
        e.getApiKeyEncrypted(), e.getTemperature() == null ? 0.3 : e.getTemperature().doubleValue(),
        e.getMaxTokens() == null ? 2048 : e.getMaxTokens(),
        e.getTimeoutSeconds() == null ? 55 : e.getTimeoutSeconds(), e.getUpdatedBy(),
        AgentTime.toOffset(e.getCreatedAt()), AgentTime.toOffset(e.getUpdatedAt()));
  }
}
