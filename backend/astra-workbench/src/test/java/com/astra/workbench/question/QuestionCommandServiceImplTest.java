package com.astra.workbench.question;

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
import com.astra.workbench.api.QuestionCommandService;
import com.astra.workbench.api.WorkbenchQueryService;
import com.astra.workbench.query.WorkbenchReadModel;
import com.astra.workbench.query.WorkbenchSupport;
import com.astra.workbench.store.entity.WbQuestionSourceMessage;
import com.astra.workbench.store.entity.WbQuestionThread;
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

/** Tests for production QuestionCommandService.create used by Agent write tools. */
class QuestionCommandServiceImplTest {
    private final SeedFixture seed = SeedFixture.seedSample();
    private final InMemoryWorkbenchStore store = InMemoryWorkbenchStore.fromSeed(seed);
    private final MessageQuery messages = new InMemoryMessageQuery(seed);
    private final UserDirectoryQuery directory = new InMemoryUserDirectoryQuery(seed);
    private final RecordingAuditService audit = new RecordingAuditService();
    private final WorkbenchReadModel readModel = new WorkbenchReadModel(store, messages,
        new InMemoryConversationQuery(seed), directory);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-29T02:00:00Z"),
        WorkbenchSupport.SHANGHAI);
    private final QuestionCommandService service = new QuestionCommandServiceImpl(
        store, readModel, messages, directory, audit, clock);
    private final CurrentUser u008 = seed.user(8);
    private final CurrentUser admin = seed.user(21);
    private final CurrentUser disabled = seed.user(19);

    @Test
    void createQuestionOnEvent2StoresAskerTimestampSourcesAndAudit() {
        try (var ignored = MDC.putCloseable("requestId", "req_test")) {
            WorkbenchQueryService.Question created = service.create(u008,
                new QuestionCommandService.Create(2L, "核对复测回单", "三条专线复测回单是否齐全？",
                    8L, List.of(803L, 814L)));
            assertThat(created.id()).isEqualTo(902L);
            assertThat(created.code()).isEqualTo("Q-N902");
            assertThat(created.title()).isEqualTo("核对复测回单");
            assertThat(created.questionText()).isEqualTo("三条专线复测回单是否齐全？");
            assertThat(created.eventId()).isEqualTo(2L);
            assertThat(created.assigneeId()).isEqualTo(8L);
            assertThat(created.status()).isEqualTo("OPEN");
            assertThat(created.sourceMessageIds()).containsExactly(803L, 814L);

            WbQuestionThread stored = store.findQuestion(902L).orElseThrow();
            assertThat(stored.getAskedBy()).isEqualTo(8L);
            assertThat(stored.getAskedAt()).isEqualTo(LocalDateTime.parse("2026-12-29T10:00:00"));
            assertThat(stored.getSourceConversationId()).isEqualTo(4L);
            assertThat(stored.getAnchorMessageId()).isEqualTo(803L);
            assertThat(stored.getDepartmentId()).isEqualTo(2L);
            assertThat(stored.getKind()).isEqualTo("咨询");
            assertThat(stored.getTopic()).isEmpty();
            List<WbQuestionSourceMessage> sources = store.listQuestionSources().stream()
                .filter(row -> row.getQuestionId() == 902L).toList();
            assertThat(sources).extracting(WbQuestionSourceMessage::getMessageId)
                .containsExactly(803L, 814L);
            assertThat(sources).extracting(WbQuestionSourceMessage::getSortOrder)
                .containsExactly(0, 1);

            assertThat(audit.entries()).hasSize(1);
            RecordingAuditService.Recorded recorded = audit.entries().get(0);
            assertThat(recorded.actor().userId()).isEqualTo(8L);
            AuditService.Entry entry = recorded.entry();
            assertThat(entry.actionType()).isEqualTo(AuditAction.QUESTION_CREATED);
            assertThat(entry.targetType()).isEqualTo(AuditTarget.QUESTION);
            assertThat(entry.targetId()).isEqualTo(902L);
            assertThat(entry.targetCode()).isEqualTo("Q-N902");
            assertThat(entry.summary()).isEqualTo("创建问题 Q-N902");
            assertThat(entry.result()).isEqualTo(AuditService.Result.SUCCESS);
            assertThat(entry.requestId()).isEqualTo("req_test");
        }
    }

    @Test
    void createWithoutAssigneeStartsUnclaimedAndIndependentQuestionIsAllowed() {
        WorkbenchQueryService.Question created = service.create(u008,
            new QuestionCommandService.Create(null, "独立问题样例", "没有父事件的问题正文",
                null, List.of(803L)));
        assertThat(created.id()).isEqualTo(902L);
        assertThat(created.eventId()).isNull();
        assertThat(created.assigneeId()).isNull();
        assertThat(created.status()).isEqualTo("UNCLAIMED");
        assertThat(store.findQuestion(902L).orElseThrow().getEventId()).isNull();
        assertThat(store.findQuestion(902L).orElseThrow().getSourceConversationId()).isEqualTo(4L);
        assertThat(audit.entries()).hasSize(1);
    }

    @Test
    void hiddenEventAndHiddenSourceAreRejectedWithoutWrites() {
        int questionsBefore = store.listQuestions().size();
        int sourcesBefore = store.listQuestionSources().size();

        assertBusinessError(() -> service.create(u008,
            new QuestionCommandService.Create(901L, "父事件不可见", "正文", 8L, List.of(803L))),
            ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.create(u008,
            new QuestionCommandService.Create(2L, "隐藏来源", "正文", 8L, List.of(819L))),
            ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.create(u008,
            new QuestionCommandService.Create(2L, "混合来源", "正文", 8L, List.of(803L, 819L))),
            ErrorCode.NOT_FOUND);

        assertThat(store.listQuestions()).hasSize(questionsBefore);
        assertThat(store.listQuestionSources()).hasSize(sourcesBefore);
        assertThat(audit.entries()).isEmpty();
    }

    @Test
    void invalidAssigneeAndActorAreRejectedWithoutWrites() {
        int questionsBefore = store.listQuestions().size();

        assertBusinessError(() -> service.create(u008,
            new QuestionCommandService.Create(2L, "停用负责人", "正文", 19L, List.of(803L))),
            ErrorCode.FORBIDDEN);
        assertBusinessError(() -> service.create(u008,
            new QuestionCommandService.Create(2L, "管理员负责人", "正文", 21L, List.of(803L))),
            ErrorCode.FORBIDDEN);
        assertBusinessError(() -> service.create(u008,
            new QuestionCommandService.Create(2L, "不存在负责人", "正文", 999L, List.of(803L))),
            ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.create(admin,
            new QuestionCommandService.Create(2L, "管理员", "正文", null, List.of(803L))),
            ErrorCode.FORBIDDEN);
        assertBusinessError(() -> service.create(disabled,
            new QuestionCommandService.Create(2L, "停用账号", "正文", null, List.of(803L))),
            ErrorCode.FORBIDDEN);

        assertThat(store.listQuestions()).hasSize(questionsBefore);
        assertThat(audit.entries()).isEmpty();
    }

    @Test
    void invalidTextAndNullSourceListAreRejected() {
        assertBusinessError(() -> service.create(u008,
            new QuestionCommandService.Create(2L, " ", "正文", null, List.of(803L))),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> service.create(u008,
            new QuestionCommandService.Create(2L, "标题", " ", null, List.of(803L))),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> service.create(u008,
            new QuestionCommandService.Create(2L, "x".repeat(201), "正文", null, List.of(803L))),
            ErrorCode.VALIDATION_ERROR);
        assertThat(audit.entries()).isEmpty();
    }

    private static void assertBusinessError(ThrowingCallable callable, ErrorCode code) {
        assertThatThrownBy(callable).isInstanceOfSatisfying(BusinessException.class,
            e -> assertThat(e.code()).isEqualTo(code));
    }
}
