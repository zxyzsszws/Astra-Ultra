package com.astra.agent.support;

import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Production transaction boundary backed by Spring's transaction manager. */
@Component
public class SpringAgentTransactions implements AgentTransactions {
  private final TransactionTemplate template;

  public SpringAgentTransactions(PlatformTransactionManager transactionManager) {
    this.template = new TransactionTemplate(transactionManager);
    this.template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  public <T> T inTransaction(Supplier<T> action) {
    return template.execute(status -> action.get());
  }
}
