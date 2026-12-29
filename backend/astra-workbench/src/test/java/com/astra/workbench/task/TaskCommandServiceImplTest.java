package com.astra.workbench.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.UserDirectoryQuery;
import com.astra.workbench.api.TaskCommandService;
import com.astra.workbench.api.WorkbenchQueryService;
import com.astra.workbench.query.WorkbenchReadModel;
import com.astra.workbench.query.WorkbenchSupport;
import com.astra.workbench.store.entity.WbTaskSourceMessage;
import com.astra.workbench.testsupport.InMemoryConversationQuery;
import com.astra.workbench.testsupport.InMemoryMessageQuery;
import com.astra.workbench.testsupport.InMemoryUserDirectoryQuery;
import com.astra.workbench.testsupport.InMemoryWorkbenchStore;
import com.astra.workbench.testsupport.RecordingAuditService;
import com.astra.workbench.testsupport.SeedFixture;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

/** Tests for production TaskCommandService.create used by Agent write tools. */
class TaskCommandServiceImplTest {
    private final SeedFixture seed = SeedFixture.seedSample();
    private final InMemoryWorkbenchStore store = InMemoryWorkbenchStore.fromSeed(seed);
    private final MessageQuery messages = new InMemoryMessageQuery(seed);
    private final UserDirectoryQuery directory = new InMemoryUserDirectoryQuery(seed);
    private final RecordingAuditService audit = new RecordingAuditService();
    private final WorkbenchReadModel readModel = new WorkbenchReadModel(store, messages,
        new InMemoryConversationQuery(seed), directory);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-29T02:00:00Z"),
        WorkbenchSupport.SHANGHAI);
    private final TaskCommandService service = new TaskCommandServiceImpl(
        store, readModel, messages, directory, audit, clock);
    private final CurrentUser u008 = seed.user(8);
    private final CurrentUser admin = seed.user(21);
    private final CurrentUser disabled = seed.user(19);

    @Test
    void createTaskOnEvent2AssignsOwnerGeneratesCodeAndAudits() {
        try (var ignored = MDC.putCloseable("requestId", "req_test")) {
            WorkbenchQueryService.Task created = service.create(u008,
                new TaskCommandService.Create(2L, "复核三条专线复测回单", 11L, "12月1日10点前",
                    List.of(803L, 814L)));
            assertThat(created.id()).isEqualTo(3L);
            assertThat(created.code()).isEqualTo("TASK-N3");
            assertThat(created.text()).isEqualTo("复核三条专线复测回单");
            assertThat(created.ownerId()).isEqualTo(11L);
            assertThat(created.status()).isEqualTo("ASSIGNED");
            assertThat(created.dueText()).isEqualTo("12月1日10点前");
            assertThat(created.sourceMessageIds()).containsExactly(803L, 814L);
            assertThat(store.findTask(3L).orElseThrow().getCreatedBy()).isEqualTo(8L);
            assertThat(store.findTask(3L).orElseThrow().getCreatedAt())
                .isEqualTo(LocalDateTime.parse("2026-12-29T10:00:00"));
            List<WbTaskSourceMessage> sources = store.listTaskSources().stream()
                .filter(row -> row.getTaskId() == 3L).toList();
            assertThat(sources).extracting(WbTaskSourceMessage::getMessageId)
                .containsExactly(803L, 814L);

            assertThat(audit.entries()).hasSize(1);
            RecordingAuditService.Recorded recorded = audit.entries().get(0);
            assertThat(recorded.actor().userId()).isEqualTo(8L);
            AuditService.Entry entry = recorded.entry();
            assertThat(entry.actionType()).isEqualTo(AuditAction.TASK_CREATED);
            assertThat(entry.targetType()).isEqualTo(AuditTarget.TASK);
            assertThat(entry.targetId()).isEqualTo(3L);
            assertThat(entry.targetCode()).isEqualTo("TASK-N3");
            assertThat(entry.summary()).isEqualTo("创建任务 TASK-N3");
            assertThat(entry.result()).isEqualTo(AuditService.Result.SUCCESS);
            assertThat(entry.requestId()).isEqualTo("req_test");
        }
    }

    @Test
    void createWithoutOwnerIsUnconfirmedAndEmptyDueTextMeansNoDueDate() {
        WorkbenchQueryService.Task created = service.create(u008,
            new TaskCommandService.Create(2L, "待认领的后续任务", null, "", List.of(803L)));
        assertThat(created.id()).isEqualTo(3L);
        assertThat(created.ownerId()).isNull();
        assertThat(created.status()).isEqualTo("UNCONFIRMED");
        assertThat(created.dueText()).isEmpty();
        assertThat(store.findTask(3L).orElseThrow().getCreatedBy()).isEqualTo(8L);
        assertThat(audit.entries()).hasSize(1);

        assertBusinessError(() -> service.create(u008,
            new TaskCommandService.Create(2L, "缺少期限空串", null, null, List.of(803L))),
            ErrorCode.VALIDATION_ERROR);
        assertThat(store.listTasks()).hasSize(3);
        assertThat(audit.entries()).hasSize(1);
    }

    @Test
    void hiddenEventHiddenSourceInvalidOwnerAndBadActorAreRejectedWithoutWrites() {
        int tasksBefore = store.listTasks().size();
        int sourcesBefore = store.listTaskSources().size();

        assertBusinessError(() -> service.create(u008,
            new TaskCommandService.Create(901L, "隐藏事件", null, "", List.of(803L))),
            ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.create(u008,
            new TaskCommandService.Create(2L, "隐藏来源", null, "", List.of(819L))),
            ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.create(u008,
            new TaskCommandService.Create(2L, "混合来源", null, "", List.of(803L, 819L))),
            ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.create(u008,
            new TaskCommandService.Create(2L, "停用负责人", 19L, "", List.of(803L))),
            ErrorCode.FORBIDDEN);
        assertBusinessError(() -> service.create(u008,
            new TaskCommandService.Create(2L, "管理员负责人", 21L, "", List.of(803L))),
            ErrorCode.FORBIDDEN);
        assertBusinessError(() -> service.create(u008,
            new TaskCommandService.Create(2L, "不存在负责人", 999L, "", List.of(803L))),
            ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.create(admin,
            new TaskCommandService.Create(2L, "管理员", null, "", List.of(803L))),
            ErrorCode.FORBIDDEN);
        assertBusinessError(() -> service.create(disabled,
            new TaskCommandService.Create(2L, "停用账号", null, "", List.of(803L))),
            ErrorCode.FORBIDDEN);

        assertThat(store.listTasks()).hasSize(tasksBefore);
        assertThat(store.listTaskSources()).hasSize(sourcesBefore);
        assertThat(audit.entries()).isEmpty();
    }

    @Test
    void invalidTextAndTooLongFieldsAreRejected() {
        assertBusinessError(() -> service.create(u008,
            new TaskCommandService.Create(2L, " ", null, "", List.of(803L))),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> service.create(u008,
            new TaskCommandService.Create(2L, "x".repeat(501), null, "", List.of(803L))),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> service.create(u008,
            new TaskCommandService.Create(2L, "任务", null, "x".repeat(101), List.of(803L))),
            ErrorCode.VALIDATION_ERROR);
        assertThat(audit.entries()).isEmpty();
    }

    private static void assertBusinessError(ThrowingCallable callable, ErrorCode code) {
        assertThatThrownBy(callable).isInstanceOfSatisfying(BusinessException.class,
            e -> assertThat(e.code()).isEqualTo(code));
    }
}
