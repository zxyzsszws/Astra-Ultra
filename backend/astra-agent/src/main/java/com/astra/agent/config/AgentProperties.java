package com.astra.agent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Runtime limits for the single Agent runtime. */
@ConfigurationProperties(prefix = "astra.agent")
public class AgentProperties {
  // Enable writes only after the compatible reader rollout. Previously stored answers stay readable.
  private boolean answerItemsEnabled;
  public boolean isAnswerItemsEnabled() { return answerItemsEnabled; }
  public void setAnswerItemsEnabled(boolean enabled) { answerItemsEnabled = enabled; }

  private int maxSteps = 16;
  private int summaryTimeoutSeconds = 900;
  private int summaryContextTokens = 8192;
  private int summaryMaxCalls = 2048;

  public int getSummaryTimeoutSeconds() { return Math.min(900, summaryTimeoutSeconds); }
  public void setSummaryTimeoutSeconds(int seconds) { summaryTimeoutSeconds = seconds; }
  public int getSummaryContextTokens() { return summaryContextTokens; }
  public void setSummaryContextTokens(int tokens) { summaryContextTokens = tokens; }
  public int getSummaryMaxCalls() { return summaryMaxCalls; }
  public void setSummaryMaxCalls(int calls) { summaryMaxCalls = calls; }
  private int runTimeoutSeconds = 120;
  private int approvalTtlMinutes = 10;
  private int threadPoolSize = 4;
  private int threadPoolQueue = 50;
  private int approvalScanMs = 5000;

  public int getMaxSteps() {
    return maxSteps;
  }

  public void setMaxSteps(int maxSteps) {
    this.maxSteps = maxSteps;
  }

  public int getRunTimeoutSeconds() {
    return runTimeoutSeconds;
  }

  public void setRunTimeoutSeconds(int runTimeoutSeconds) {
    this.runTimeoutSeconds = runTimeoutSeconds;
  }

  public int getApprovalTtlMinutes() {
    return approvalTtlMinutes;
  }

  public void setApprovalTtlMinutes(int approvalTtlMinutes) {
    this.approvalTtlMinutes = approvalTtlMinutes;
  }

  public int getThreadPoolSize() {
    return threadPoolSize;
  }

  public void setThreadPoolSize(int threadPoolSize) {
    this.threadPoolSize = threadPoolSize;
  }

  public int getThreadPoolQueue() {
    return threadPoolQueue;
  }

  public void setThreadPoolQueue(int threadPoolQueue) {
    this.threadPoolQueue = threadPoolQueue;
  }

  public int getApprovalScanMs() {
    return approvalScanMs;
  }

  public void setApprovalScanMs(int approvalScanMs) {
    this.approvalScanMs = approvalScanMs;
  }
}
