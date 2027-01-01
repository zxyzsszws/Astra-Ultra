package com.astra.agent.support;

import java.util.function.Supplier;

/** Programmatic transaction boundary for agent state changes (testable without a Spring context). */
public interface AgentTransactions {
  <T> T inTransaction(Supplier<T> action);

  default void inTransaction(Runnable action) {
    inTransaction(() -> {
      action.run();
      return null;
    });
  }
}
