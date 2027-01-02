package com.astra.workbench.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.common.security.CurrentUser;
import com.astra.workbench.api.QuestionCommandService;
import com.astra.workbench.api.TaskCommandService;
import com.astra.workbench.query.WorkbenchReadModel;
import com.astra.workbench.query.WorkbenchSupport;
import com.astra.workbench.question.QuestionCommandServiceImpl;
import com.astra.workbench.reply.WorkbenchReplyService;
import com.astra.workbench.store.entity.WbQuestionThread;
import com.astra.workbench.store.entity.WbTask;
import com.astra.workbench.task.TaskCommandServiceImpl;
import com.astra.workbench.todo.PersonalTodoService;
import com.astra.workbench.web.dto.WorkbenchDtos;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;

/**
 * Verifies @Transactional rollback around workbench orchestration using Spring's transaction
 * interceptor and an in-memory transaction manager that snapshots/restores the wb store, core
 * message stub and audit stub. Real MySQL/MyBatis transaction behavior still needs container tests.
 */
class WorkbenchTransactionRollbackTest {
    private SeedFixture seed;
    private InMemoryWorkbenchStore store;
    private InMemoryMessageCommand messageCommand;
    private RecordingAuditService audit;
    private WorkbenchReplyService replyService;
    private QuestionCommandService questionService;
    private TaskCommandService taskService;
    private PersonalTodoService todoService;

    @BeforeEach
    void setUp() {
        seed = SeedFixture.seedSample();
        store = InMemoryWorkbenchStore.fromSeed(seed);
        messageCommand = new InMemoryMessageCommand(seed);
        audit = new RecordingAuditService();
        InMemoryMessageQuery messages = new InMemoryMessageQuery(seed);
        InMemoryConversationQuery conversations = new InMemoryConversationQuery(seed);
        InMemoryUserDirectoryQuery directory = new InMemoryUserDirectoryQuery(seed);
        WorkbenchReadModel readModel = new WorkbenchReadModel(store, messages, conversations, directory);
        Clock clock = Clock.fixed(Instant.parse("2026-12-29T02:00:00Z"), WorkbenchSupport.SHANGHAI);
        SnapshotTransactionManager txManager = new SnapshotTransactionManager(seed, store, messageCommand);
        replyService = transactional(new WorkbenchReplyService(store, readModel, messages,
            conversations, messageCommand, audit, clock), txManager, WorkbenchReplyService.class);
        questionService = transactional(new QuestionCommandServiceImpl(store, readModel, messages,
            directory, audit, clock), txManager, QuestionCommandService.class);
        taskService = transactional(new TaskCommandServiceImpl(store, readModel, messages, directory,
            audit, clock), txManager, TaskCommandService.class);
        todoService = transactional(new PersonalTodoService(store, readModel, audit, clock),
            txManager, PersonalTodoService.class);
    }

    @Test
    void replyRollsBackMessageReplyStatusAndAuditWhenAuditFails() {
        CurrentUser u008 = seed.user(8);
        audit.failWith(new IllegalStateException("模拟审计写入失败"));
        assertThatThrownBy(() -> replyService.reply(u008,
            new WorkbenchDtos.ReplyRequest(4L, 20L, "回滚测试", 803L, List.of(803L)),
            "rollback-reply", "req_rollback"))
            .isInstanceOf(IllegalStateException.class);

        assertThat(seed.messages()).hasSize(11);
        assertThat(store.listQuestionReplies()).isEmpty();
        assertThat(store.findQuestion(20L).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertThat(audit.entries()).isEmpty();
        assertThat(messageCommand.clientKeyBindings()).isEmpty();

        audit.clearFailure();
        WorkbenchDtos.ReplyResultDto result = replyService.reply(u008,
            new WorkbenchDtos.ReplyRequest(4L, 20L, "回滚测试", 803L, List.of(803L)),
            "rollback-reply", "req_rollback");
        assertThat(result.deduplicated()).isFalse();
        assertThat(result.message().id()).isGreaterThanOrEqualTo(10001L);
        assertThat(store.findQuestionReplyByMessage(result.message().id())).isPresent();
        assertThat(store.findQuestion(20L).orElseThrow().getStatus()).isEqualTo("REPLIED");
        assertThat(store.listQuestionReplies()).hasSize(1);
        assertThat(audit.entries()).hasSize(1);
    }

    @Test
    void questionAndTaskCreationRollBackWhenAuditFails() {
        CurrentUser u008 = seed.user(8);
        audit.failWith(new IllegalStateException("模拟审计写入失败"));
        assertThatThrownBy(() -> questionService.create(u008,
            new QuestionCommandService.Create(2L, "回滚问题", "正文", 8L, List.of(803L))))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> taskService.create(u008,
            new TaskCommandService.Create(2L, "回滚任务", 8L, "", List.of(803L))))
            .isInstanceOf(IllegalStateException.class);
        assertThat(store.listQuestions()).hasSize(4);
        assertThat(store.listQuestionSources()).hasSize(5);
        assertThat(store.listTasks()).hasSize(2);
        assertThat(store.listTaskSources()).hasSize(4);
        assertThat(audit.entries()).isEmpty();

        audit.clearFailure();
        var question = questionService.create(u008,
            new QuestionCommandService.Create(2L, "回滚后重试问题", "正文", 8L, List.of(803L)));
        var task = taskService.create(u008,
            new TaskCommandService.Create(2L, "回滚后重试任务", 8L, "", List.of(803L)));
        assertThat(question.id()).isEqualTo(902L);
        assertThat(question.code()).isEqualTo("Q-N902");
        assertThat(task.id()).isEqualTo(3L);
        assertThat(task.code()).isEqualTo("TASK-N3");
        assertThat(audit.entries()).hasSize(2);
    }

    @Test
    void personalTodoRollsBackWhenAuditFails() {
        CurrentUser u008 = seed.user(8);
        WbTask task = new WbTask();
        task.setId(3L);
        task.setCode("TASK-003");
        task.setEventId(2L);
        task.setTaskText("核对复测进度");
        task.setOwnerId(8L);
        task.setStatus("ASSIGNED");
        task.setDueText("");
        task.setCreatedAt(LocalDateTime.parse("2026-11-03T09:00:00"));
        task.setUpdatedAt(LocalDateTime.parse("2026-11-03T09:00:00"));
        store.putTask(task);
        store.putTaskSource(3L, 803L, 0);

        audit.failWith(new IllegalStateException("模拟审计写入失败"));
        assertThatThrownBy(() -> todoService.upsert(u008, 3L,
            new WorkbenchDtos.PersonalTodoRequest("回滚待办", LocalDate.parse("2026-12-31")),
            "req_rollback"))
            .isInstanceOf(IllegalStateException.class);
        assertThat(store.listPersonalTodosByUser(8L)).isEmpty();
        assertThat(audit.entries()).isEmpty();

        audit.clearFailure();
        WorkbenchDtos.PersonalTodoDto todo = todoService.upsert(u008, 3L,
            new WorkbenchDtos.PersonalTodoRequest("回滚后待办", LocalDate.parse("2026-12-31")),
            "req_rollback");
        assertThat(todo.id()).isEqualTo(1L);
        assertThat(store.listPersonalTodosByUser(8L)).hasSize(1);
        assertThat(audit.entries()).hasSize(1);
    }

    @Test
    void crossSessionReplyRollbackLeavesMessageOtherQuestionAndReplyBindingUntouched() {
        CurrentUser u008 = seed.user(8);
        WbQuestionThread other = new WbQuestionThread();
        other.setId(902L);
        other.setCode("Q-902");
        other.setEventId(2L);
        other.setTitle("同事件第二个问题");
        other.setQuestionText("回滚时不能改动其他问题。");
        other.setAskedBy(11L);
        other.setAskedAt(LocalDateTime.parse("2026-12-29T09:00:00"));
        other.setSourceConversationId(4L);
        other.setAnchorMessageId(803L);
        other.setAssigneeId(8L);
        other.setStatus("OPEN");
        other.setKind("咨询");
        other.setTopic("");
        other.setVerifySummary("");
        other.setCreatedAt(LocalDateTime.parse("2026-12-29T09:00:00"));
        other.setUpdatedAt(LocalDateTime.parse("2026-12-29T09:00:00"));
        store.putQuestion(other);
        store.putQuestionSource(902L, 803L, 0);

        audit.failWith(new IllegalStateException("模拟审计写入失败"));
        assertThatThrownBy(() -> replyService.reply(u008,
            new WorkbenchDtos.ReplyRequest(1L, 20L, "跨会话回滚测试", null, List.of(814L)),
            "rollback-cross-session", "req_rollback"))
            .isInstanceOf(IllegalStateException.class);

        assertThat(seed.messages()).hasSize(11);
        assertThat(store.listQuestionReplies()).isEmpty();
        assertThat(store.findQuestion(20L).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertThat(store.findQuestion(902L).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertThat(audit.entries()).isEmpty();
        assertThat(messageCommand.clientKeyBindings()).isEmpty();

        audit.clearFailure();
        WorkbenchDtos.ReplyResultDto result = replyService.reply(u008,
            new WorkbenchDtos.ReplyRequest(1L, 20L, "跨会话回滚测试", null, List.of(814L)),
            "rollback-cross-session", "req_rollback");
        assertThat(result.message().conversationId()).isEqualTo(1L);
        assertThat(store.findQuestion(20L).orElseThrow().getStatus()).isEqualTo("REPLIED");
        assertThat(store.findQuestion(902L).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertThat(store.listQuestionReplies()).hasSize(1);
        assertThat(audit.entries()).hasSize(1);
    }

    @SuppressWarnings("deprecation")
    private static <T> T transactional(T target, PlatformTransactionManager txManager, Class<T> type) {
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(txManager, new AnnotationTransactionAttributeSource()));
        return type.cast(factory.getProxy());
    }

    static final class SnapshotTransactionManager implements PlatformTransactionManager {
        private final SeedFixture seed;
        private final InMemoryWorkbenchStore store;
        private final InMemoryMessageCommand messageCommand;
        private final ThreadLocal<State> active = new ThreadLocal<>();

        SnapshotTransactionManager(SeedFixture seed, InMemoryWorkbenchStore store,
                                   InMemoryMessageCommand messageCommand) {
            this.seed = seed;
            this.store = store;
            this.messageCommand = messageCommand;
        }

        private record State(SeedFixture.FixtureState fixture, InMemoryWorkbenchStore.State store,
                             InMemoryMessageCommand.State command) {}

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            if (active.get() == null) {
                active.set(new State(seed.snapshot(), store.snapshot(), messageCommand.snapshot()));
            }
            return new SimpleTransactionStatus(true);
        }

        @Override
        public void commit(TransactionStatus status) {
            active.remove();
        }

        @Override
        public void rollback(TransactionStatus status) {
            State state = active.get();
            if (state != null) {
                seed.restore(state.fixture);
                store.restore(state.store);
                messageCommand.restore(state.command);
                active.remove();
            }
        }
    }
}
