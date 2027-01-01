package com.astra.agent.config;

import java.time.Clock;
import java.util.concurrent.Executor;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(AgentProperties.class)
@MapperScan(basePackages = "com.astra.agent", annotationClass = Mapper.class)
public class AgentConfiguration {

  @Bean
  public Clock agentClock() {
    return Clock.system(com.astra.agent.support.AgentTime.ZONE);
  }

  @Bean(name = "agentRunExecutor")
  public Executor agentRunExecutor(AgentProperties properties) {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(Math.max(1, properties.getThreadPoolSize()));
    executor.setMaxPoolSize(Math.max(properties.getThreadPoolSize(), properties.getThreadPoolSize() * 2));
    executor.setQueueCapacity(Math.max(1, properties.getThreadPoolQueue()));
    executor.setThreadNamePrefix("agent-run-");
    executor.setWaitForTasksToCompleteOnShutdown(false);
    executor.initialize();
    return executor;
  }
}
