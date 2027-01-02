package com.astra.app;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class AgentBudgetTest {
  @Test
  void applicationDefaultsAndDeploymentOverrides() throws IOException {
    var env = new MockEnvironment();
    var yaml = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
    yaml.forEach(env.getPropertySources()::addLast);
    check(env, "max-steps", "ASTRA_AGENT_MAX_STEPS", 16, 12);
    check(env, "run-timeout-seconds", "ASTRA_AGENT_RUN_TIMEOUT_SECONDS", 120, 60);
    check(env, "summary-timeout-seconds", "ASTRA_AGENT_SUMMARY_TIMEOUT_SECONDS", 900, 480);
    check(env, "summary-context-tokens", "ASTRA_AGENT_SUMMARY_CONTEXT_TOKENS", 8192, 4096);
    check(env, "summary-max-calls", "ASTRA_AGENT_SUMMARY_MAX_CALLS", 2048, 1024);
    check(env, "approval-ttl-minutes", "ASTRA_AGENT_APPROVAL_TTL_MINUTES", 10, 5);
  }

  private void check(MockEnvironment env, String property, String variable, int expected, int override) {
    String key = "astra.agent." + property;
    assertThat(env.getRequiredProperty(key, Integer.class)).as(key).isEqualTo(expected);
    env.setProperty(variable, Integer.toString(override));
    assertThat(env.getRequiredProperty(key, Integer.class)).as(variable).isEqualTo(override);
  }
}
