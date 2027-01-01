package com.astra.agent.model;

import java.util.Optional;

public interface ModelConfigRepository {
  Optional<ModelConfig> findDefault();

  ModelConfig save(ModelConfig config);
}
