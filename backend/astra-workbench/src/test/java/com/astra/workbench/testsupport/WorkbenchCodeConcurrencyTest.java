package com.astra.workbench.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditService;
import com.astra.workbench.api.QuestionCommandService;
import com.astra.workbench.api.TaskCommandService;
import com.astra.workbench.api.WorkbenchQueryService;
import com.astra.workbench.question.QuestionCommandServiceImpl;
import com.astra.workbench.query.WorkbenchReadModel;
import com.astra.workbench.query.WorkbenchSupport;
import com.astra.workbench.store.WorkbenchStore;
import com.astra.workbench.store.entity.WbQuestionThread;
import com.astra.workbench.store.entity.WbTask;
import com.astra.workbench.task.TaskCommandServiceImpl;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** Concurrent question/task numbering tests; CyclicBarrier forces overlap without sleeps. */
class WorkbenchCodeConcurrencyTest {
    private final SeedFixture seed = SeedFixture.seedSample();
    private final InMemoryWorkbenchStore backing = InMemoryWorkbenchStore.fromSeed(seed);
    private final CyclicBarrier insertBarrier = new CyclicBarrier(2);
    private final ThreadLocal<TxContext> txContexts = new ThreadLocal<>();
    private final ThreadLocal<Boolean> failAudit = ThreadLocal.withInitial(() -> false);
    private final List<AuditService.Entry> committedAudits = new ArrayList<>();
    private final InMemoryWorkbenchStore rawStore = backing;

    private record TxContext(List<Runnable> undo, List<AuditService.Entry> audits) {}

    @Test
    void concurrentDifferentQuestionRequestsBothCommitUniqueCodesAndSingleAudits() throws Exception {
        int questionsBefore = backing.listQuestions().size();
        int sourcesBefore = backing.listQuestionSources().size();
        int auditsBefore = auditSize();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<WorkbenchQueryService.Question> first = pool.submit(questionCall(
                new QuestionCommandService.Create(2L, "并发问题甲", "正文甲", 8L, List.of(803L))));
            Future<WorkbenchQueryService.Question> second = pool.submit(questionCall(
                new QuestionCommandService.Create(2L, "并发问题乙", "正文乙", 8L, List.of(814L))));
            WorkbenchQueryService.Question q1 = first.get(15, TimeUnit.SECONDS);
            WorkbenchQueryService.Question q2 = second.get(15, TimeUnit.SECONDS);

            assertThat(q1.code()).isEqualTo("Q-N" + q1.id());
            assertThat(q2.code()).isEqualTo("Q-N" + q2.id()).isNotEqualTo(q1.code());
            assertThat(backing.listQuestions()).hasSize(questionsBefore + 2);
            assertThat(backing.listQuestionSources()).hasSize(sourcesBefore + 2);
            assertThat(backing.listQuestions()).noneMatch(row -> row.getCode().contains("TMP"))
                .extracting(WbQuestionThread::getCode).doesNotHaveDuplicates();
            assertThat(backing.findQuestion(20L).orElseThrow().getCode()).isEqualTo("Q-101");
            assertThat(auditSnapshot()).hasSize(auditsBefore + 2);
            assertThat(auditSnapshot()).filteredOn(e -> e.actionType()
                == com.astra.core.api.AuditAction.QUESTION_CREATED)
                .extracting(AuditService.Entry::targetCode)
                .containsExactlyInAnyOrder(q1.code(), q2.code());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentDifferentTaskRequestsBothCommitUniqueCodesAndSingleAudits() throws Exception {
        int tasksBefore = backing.listTasks().size();
        int sourcesBefore = backing.listTaskSources().size();
        int auditsBefore = auditSize();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<WorkbenchQueryService.Task> first = pool.submit(taskCall(
                new TaskCommandService.Create(2L, "并发任务甲", 8L, "", List.of(803L))));
            Future<WorkbenchQueryService.Task> second = pool.submit(taskCall(
                new TaskCommandService.Create(2L, "并发任务乙", 11L, "今日内", List.of(814L))));
            WorkbenchQueryService.Task t1 = first.get(15, TimeUnit.SECONDS);
            WorkbenchQueryService.Task t2 = second.get(15, TimeUnit.SECONDS);

            assertThat(t1.code()).isEqualTo("TASK-N" + t1.id());
            assertThat(t2.code()).isEqualTo("TASK-N" + t2.id()).isNotEqualTo(t1.code());
            assertThat(backing.listTasks()).hasSize(tasksBefore + 2);
            assertThat(backing.listTaskSources()).hasSize(sourcesBefore + 2);
            assertThat(backing.listTasks()).noneMatch(row -> row.getCode().contains("TMP"))
                .extracting(WbTask::getCode).doesNotHaveDuplicates();
            assertThat(backing.findTask(1L).orElseThrow().getCode()).isEqualTo("TASK-001");
            assertThat(auditSnapshot()).hasSize(auditsBefore + 2);
            assertThat(auditSnapshot()).filteredOn(e -> e.actionType()
                == com.astra.core.api.AuditAction.TASK_CREATED)
                .extracting(AuditService.Entry::targetCode)
                .containsExactlyInAnyOrder(t1.code(), t2.code());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentAuditFailureLeavesNoPartialQuestionSourcesOrAudit() throws Exception {
        int questionsBefore = backing.listQuestions().size();
        int sourcesBefore = backing.listQuestionSources().size();
        int auditsBefore = auditSize();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<WorkbenchQueryService.Question> failing = pool.submit(questionCall(
                new QuestionCommandService.Create(2L, "失败问题不得残留", "失败正文", 8L, List.of(803L, 814L)),
                true));
            Future<WorkbenchQueryService.Question> succeeding = pool.submit(questionCall(
                new QuestionCommandService.Create(2L, "成功问题正常提交", "成功正文", 8L, List.of(803L)),
                false));
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> failing.get(15, TimeUnit.SECONDS))
                .isInstanceOf(java.util.concurrent.ExecutionException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
            WorkbenchQueryService.Question ok = succeeding.get(15, TimeUnit.SECONDS);

            assertThat(backing.listQuestions()).hasSize(questionsBefore + 1)
                .noneMatch(row -> row.getTitle().equals("失败问题不得残留"));
            assertThat(backing.findQuestion(ok.id())).isPresent();
            assertThat(backing.listQuestionSources()).hasSize(sourcesBefore + 1);
            assertThat(auditSnapshot()).hasSize(auditsBefore + 1);
            assertThat(auditSnapshot().get(auditSnapshot().size() - 1).targetCode())
                .isEqualTo(ok.code());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentAuditFailureLeavesNoPartialTaskSourcesOrAudit() throws Exception {
        int tasksBefore = backing.listTasks().size();
        int sourcesBefore = backing.listTaskSources().size();
        int auditsBefore = auditSize();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<WorkbenchQueryService.Task> failing = pool.submit(taskCall(
                new TaskCommandService.Create(2L, "失败任务不得残留", 8L, "", List.of(803L, 814L)), true));
            Future<WorkbenchQueryService.Task> succeeding = pool.submit(taskCall(
                new TaskCommandService.Create(2L, "成功任务正常提交", 11L, "", List.of(814L)), false));
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> failing.get(15, TimeUnit.SECONDS))
                .isInstanceOf(java.util.concurrent.ExecutionException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
            WorkbenchQueryService.Task ok = succeeding.get(15, TimeUnit.SECONDS);

            assertThat(backing.listTasks()).hasSize(tasksBefore + 1)
                .noneMatch(row -> row.getTaskText().equals("失败任务不得残留"));
            assertThat(backing.findTask(ok.id())).isPresent();
            assertThat(backing.listTaskSources()).hasSize(sourcesBefore + 1);
            assertThat(auditSnapshot()).hasSize(auditsBefore + 1);
            assertThat(auditSnapshot().get(auditSnapshot().size() - 1).targetCode())
                .isEqualTo(ok.code());
        } finally {
            pool.shutdownNow();
        }
    }

    private Callable<WorkbenchQueryService.Question> questionCall(
            QuestionCommandService.Create command) {
        return questionCall(command, false);
    }

    private Callable<WorkbenchQueryService.Question> questionCall(
            QuestionCommandService.Create command, boolean auditFailure) {
        WorkbenchStore proxied = storeProxy();
        QuestionCommandService service = transactional(new QuestionCommandServiceImpl(proxied,
            new WorkbenchReadModel(proxied, new InMemoryMessageQuery(seed),
                new InMemoryConversationQuery(seed), new InMemoryUserDirectoryQuery(seed)),
            new InMemoryMessageQuery(seed), new InMemoryUserDirectoryQuery(seed),
            new TxAuditService(), Clock.fixed(Instant.parse("2026-12-29T02:00:00Z"),
                WorkbenchSupport.SHANGHAI)), QuestionCommandService.class);
        CurrentUser actor = seed.user(8);
        return () -> {
            failAudit.set(auditFailure);
            try {
                return service.create(actor, command);
            } finally {
                failAudit.remove();
            }
        };
    }

    private Callable<WorkbenchQueryService.Task> taskCall(TaskCommandService.Create command) {
        return taskCall(command, false);
    }

    private Callable<WorkbenchQueryService.Task> taskCall(TaskCommandService.Create command,
                                                           boolean auditFailure) {
        WorkbenchStore proxied = storeProxy();
        TaskCommandService service = transactional(new TaskCommandServiceImpl(proxied,
            new WorkbenchReadModel(proxied, new InMemoryMessageQuery(seed),
                new InMemoryConversationQuery(seed), new InMemoryUserDirectoryQuery(seed)),
            new InMemoryMessageQuery(seed), new InMemoryUserDirectoryQuery(seed),
            new TxAuditService(), Clock.fixed(Instant.parse("2026-12-29T02:00:00Z"),
                WorkbenchSupport.SHANGHAI)), TaskCommandService.class);
        CurrentUser actor = seed.user(8);
        return () -> {
            failAudit.set(auditFailure);
            try {
                return service.create(actor, command);
            } finally {
                failAudit.remove();
            }
        };
    }

    private WorkbenchStore storeProxy() {
        return (WorkbenchStore) Proxy.newProxyInstance(WorkbenchStore.class.getClassLoader(),
            new Class<?>[]{WorkbenchStore.class}, (proxy, method, args) -> {
                String name = method.getName();
                try {
                    if (name.equals("insertQuestion")) {
                        insertBarrier.await(10, TimeUnit.SECONDS);
                        WbQuestionThread row = (WbQuestionThread) args[0];
                        synchronized (rawStore) {
                            if (rawStore.listQuestions().stream()
                                    .anyMatch(q -> q.getCode().equals(row.getCode()))) {
                                throw new DuplicateKeyException("Duplicate question code " + row.getCode());
                            }
                            WbQuestionThread inserted = (WbQuestionThread) invoke(method, args);
                            long id = inserted.getId();
                            txContexts.get().undo().add(() -> {
                                synchronized (rawStore) {
                                    rawStore.removeQuestion(id);
                                }
                            });
                            return inserted;
                        }
                    }
                    if (name.equals("insertTask")) {
                        insertBarrier.await(10, TimeUnit.SECONDS);
                        WbTask row = (WbTask) args[0];
                        synchronized (rawStore) {
                            if (rawStore.listTasks().stream()
                                    .anyMatch(t -> t.getCode().equals(row.getCode()))) {
                                throw new DuplicateKeyException("Duplicate task code " + row.getCode());
                            }
                            WbTask inserted = (WbTask) invoke(method, args);
                            long id = inserted.getId();
                            txContexts.get().undo().add(() -> {
                                synchronized (rawStore) {
                                    rawStore.removeTask(id);
                                }
                            });
                            return inserted;
                        }
                    }
                    if (name.equals("updateQuestionCode") || name.equals("updateTaskCode")) {
                        synchronized (rawStore) {
                            String code = (String) args[1];
                            boolean exists = name.equals("updateQuestionCode")
                                ? rawStore.listQuestions().stream().anyMatch(q -> q.getCode().equals(code)
                                    && !q.getId().equals(args[0]))
                                : rawStore.listTasks().stream().anyMatch(t -> t.getCode().equals(code)
                                    && !t.getId().equals(args[0]));
                            if (exists) {
                                throw new DuplicateKeyException("Duplicate code " + code);
                            }
                            return invoke(method, args);
                        }
                    }
                    synchronized (rawStore) {
                        return invoke(method, args);
                    }
                } catch (java.util.concurrent.TimeoutException | java.util.concurrent.BrokenBarrierException
                         | InterruptedException e) {
                    if (e instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    throw new IllegalStateException("Controlled concurrency barrier failed", e);
                }
            });
    }

    private Object invoke(java.lang.reflect.Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(rawStore, args);
        } catch (InvocationTargetException e) {
            throw e.getTargetException();
        }
    }

    private final class TxAuditService implements AuditService {
        @Override
        public void append(CurrentUser actor, Entry entry) {
            if (failAudit.get()) {
                throw new IllegalStateException("模拟并发审计失败");
            }
            TxContext context = txContexts.get();
            if (context == null) {
                synchronized (committedAudits) {
                    committedAudits.add(entry);
                }
            } else {
                context.audits().add(entry);
            }
        }
    }

    private PlatformTransactionManager txManager() {
        return new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                txContexts.set(new TxContext(new ArrayList<>(), new ArrayList<>()));
                return new SimpleTransactionStatus(true);
            }

            @Override
            public void commit(TransactionStatus status) {
                TxContext context = txContexts.get();
                synchronized (committedAudits) {
                    committedAudits.addAll(context.audits());
                }
                txContexts.remove();
            }

            @Override
            public void rollback(TransactionStatus status) {
                TxContext context = txContexts.get();
                if (context != null) {
                    synchronized (rawStore) {
                        for (int i = context.undo().size() - 1; i >= 0; i--) {
                            context.undo().get(i).run();
                        }
                    }
                }
                txContexts.remove();
            }
        };
    }

    @SuppressWarnings("deprecation")
    private <T> T transactional(T target, Class<T> type) {
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(txManager(),
            new AnnotationTransactionAttributeSource()));
        return type.cast(factory.getProxy());
    }

    private int auditSize() {
        synchronized (committedAudits) {
            return committedAudits.size();
        }
    }

    private List<AuditService.Entry> auditSnapshot() {
        synchronized (committedAudits) {
            return List.copyOf(committedAudits);
        }
    }
}
