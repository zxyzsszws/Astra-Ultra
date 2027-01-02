package com.astra.workbench.reply;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.MessageCommand;
import com.astra.core.api.MessageQuery;
import com.astra.workbench.query.WorkbenchReadModel;
import com.astra.workbench.query.WorkbenchSupport;
import com.astra.workbench.store.entity.WbEvent;
import com.astra.workbench.store.entity.WbEventEvidence;
import com.astra.workbench.store.entity.WbQuestionReply;
import com.astra.workbench.store.entity.WbQuestionThread;
import com.astra.workbench.testsupport.InMemoryConversationQuery;
import com.astra.workbench.testsupport.InMemoryMessageCommand;
import com.astra.workbench.testsupport.InMemoryMessageQuery;
import com.astra.workbench.testsupport.InMemoryUserDirectoryQuery;
import com.astra.workbench.testsupport.InMemoryWorkbenchStore;
import com.astra.workbench.testsupport.RecordingAuditService;
import com.astra.workbench.testsupport.SeedFixture;
import com.astra.workbench.web.dto.WorkbenchDtos;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** Tests for workbench reply orchestration, replay/conflict and visibility checks. */
class WorkbenchReplyServiceTest {
    private final SeedFixture seed = SeedFixture.seedSample();
    private final InMemoryWorkbenchStore store = InMemoryWorkbenchStore.fromSeed(seed);
    private final MessageQuery messages = new InMemoryMessageQuery(seed);
    private final ConversationQuery conversations = new InMemoryConversationQuery(seed);
    private final InMemoryUserDirectoryQuery directory = new InMemoryUserDirectoryQuery(seed);
    private final RecordingAuditService audit = new RecordingAuditService();
    private final InMemoryMessageCommand messageCommand = new InMemoryMessageCommand(seed);
    private final WorkbenchReadModel readModel = new WorkbenchReadModel(store, messages,
        conversations, directory);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-29T02:00:00Z"),
        WorkbenchSupport.SHANGHAI);
    private final WorkbenchReplyService service = new WorkbenchReplyService(
        store, readModel, messages, conversations, messageCommand, audit, clock);
    private final CurrentUser u008 = seed.user(8);
    private final CurrentUser u001 = seed.user(1);

    @Test
    void replyWithQuestionCreatesMessageReplyRowStatusAndAuditInOneCall() {
        int messagesBefore = seed.messages().size();
        WorkbenchDtos.ReplyResultDto result = service.reply(u008,
            new WorkbenchDtos.ReplyRequest(4L, 20L, "三条专线已复测通过，请客户确认。", 803L,
                List.of(803L, 660L)), "reply-key-1", "req_test");

        assertThat(result.deduplicated()).isFalse();
        assertThat(result.message().id()).isEqualTo(10001L);
        assertThat(result.message().code()).isEqualTo("MA010001");
        assertThat(result.message().conversationId()).isEqualTo(4L);
        assertThat(result.message().senderId()).isEqualTo(8L);
        assertThat(result.message().senderName()).isEqualTo("张涛");
        assertThat(result.message().sentAt())
            .isEqualTo(java.time.OffsetDateTime.parse("2026-12-29T10:00:00+08:00"));
        assertThat(result.message().replyTo().messageId()).isEqualTo(803L);
        assertThat(result.message().replyTo().senderName()).isEqualTo("黄博");
        assertThat(result.message().replyTo().contentPreview()).contains("接续完成");
        assertThat(result.question()).isEqualTo(new WorkbenchDtos.QuestionRefDto(
            20L, "Q-101", "三条专线复测是否完成", "REPLIED", 2L));

        assertThat(seed.messages()).hasSize(messagesBefore + 1);
        assertThat(store.findQuestion(20L).orElseThrow().getStatus()).isEqualTo("REPLIED");
        assertThat(store.findQuestionReplyByMessage(10001L).orElseThrow().getQuestionId())
            .isEqualTo(20L);
        assertThat(audit.entries()).hasSize(1);
        RecordingAuditService.Recorded recorded = audit.entries().get(0);
        assertThat(recorded.actor().userId()).isEqualTo(8L);
        AuditService.Entry entry = recorded.entry();
        assertThat(entry.actionType()).isEqualTo(AuditAction.WORKBENCH_REPLY_SENT);
        assertThat(entry.targetType()).isEqualTo(AuditTarget.MESSAGE);
        assertThat(entry.targetId()).isEqualTo(10001L);
        assertThat(entry.targetCode()).isEqualTo("MA010001");
        assertThat(entry.summary()).contains("Q-101");
        assertThat(entry.summary()).doesNotContain("三条专线已复测通过");
        assertThat(entry.result()).isEqualTo(AuditService.Result.SUCCESS);
        assertThat(entry.requestId()).isEqualTo("req_test");
    }

    @Test
    void replayReturnsSameMessageAndDoesNotDuplicateReplyRowOrAudit() {
        WorkbenchDtos.ReplyRequest request = new WorkbenchDtos.ReplyRequest(4L, 20L,
            "三条专线已复测通过，请客户确认。", 803L, List.of(803L, 660L));
        WorkbenchDtos.ReplyResultDto first = service.reply(u008, request, "reply-key-1", "req_test");
        WorkbenchDtos.ReplyResultDto replay = service.reply(u008, request, "reply-key-1", "req_test");

        assertThat(replay.deduplicated()).isTrue();
        assertThat(replay.message().id()).isEqualTo(first.message().id());
        assertThat(replay.question().status()).isEqualTo("REPLIED");
        assertThat(store.listQuestionReplies()).hasSize(1);
        assertThat(store.findQuestion(20L).orElseThrow().getStatus()).isEqualTo("REPLIED");
        assertThat(audit.entries()).hasSize(1);

        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, 24L, "三条专线已复测通过，请客户确认。", 803L, List.of(803L, 660L)),
            "reply-key-1", "req_test"), ErrorCode.CONFLICT);
        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, 20L, "不同正文", 803L, List.of(803L, 660L)),
            "reply-key-1", "req_test"), ErrorCode.CONFLICT);
        assertThat(store.listQuestionReplies()).hasSize(1);
        assertThat(audit.entries()).hasSize(1);
    }

    @Test
    void deduplicatedMessageWithDifferentQuestionIsConflictAndNeverRebound() {
        WorkbenchDtos.ReplyResultDto first = service.reply(u008,
            new WorkbenchDtos.ReplyRequest(4L, 20L, "已有消息", null, List.of()), "k-original",
            "req_test");
        MessageQuery.Message existing = seed.message(first.message().id());
        MessageCommand replayStub = (actor, command) -> new MessageCommand.Result(existing, true);
        RecordingAuditService replayAudit = new RecordingAuditService();
        WorkbenchReplyService replayService = new WorkbenchReplyService(store, readModel, messages,
            conversations, replayStub, replayAudit, clock);

        assertBusinessError(() -> replayService.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, null, "已有消息", null, List.of()), "k-replay", "req_test"), ErrorCode.CONFLICT);
        assertBusinessError(() -> replayService.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, 901L, "已有消息", null, List.of()), "k-replay", "req_test"), ErrorCode.CONFLICT);
        WorkbenchDtos.ReplyResultDto matched = replayService.reply(u008,
            new WorkbenchDtos.ReplyRequest(4L, 20L, "已有消息", null, List.of()), "k-replay",
            "req_test");
        assertThat(matched.deduplicated()).isTrue();
        assertThat(matched.question().id()).isEqualTo(20L);
        assertThat(matched.question().status()).isEqualTo("REPLIED");

        WbQuestionReply binding = store.findQuestionReplyByMessage(existing.id()).orElseThrow();
        assertThat(binding.getQuestionId()).isEqualTo(20L);
        assertThat(store.listQuestionReplies()).hasSize(1);
        assertThat(replayAudit.entries()).isEmpty();
        assertThat(store.findQuestion(901L).orElseThrow().getStatus()).isEqualTo("OPEN");
    }

    @Test
    void replayReadsBindingAndQuestionStatusOutsideAnOlderSnapshot() {
        InMemoryWorkbenchStore.State olderSnapshot = store.snapshot();
        WorkbenchDtos.ReplyRequest request = new WorkbenchDtos.ReplyRequest(4L, 20L,
            "旧快照中的合法重放", null, List.of());
        WorkbenchDtos.ReplyResultDto first = service.reply(u008, request, "k-old-snapshot", "req_first");

        store.useStaleReplayView(olderSnapshot);
        try {
            WorkbenchDtos.ReplyResultDto replay =
                service.reply(u008, request, "k-old-snapshot", "req_replay");
            assertThat(replay.deduplicated()).isTrue();
            assertThat(replay.message().id()).isEqualTo(first.message().id());
            assertThat(replay.question().id()).isEqualTo(20L);
            assertThat(replay.question().status()).isEqualTo("REPLIED");
            assertThat(store.findQuestionReplyByMessageForShare(first.message().id())).isPresent();
            assertThat(audit.entries()).hasSize(1);
        } finally {
            store.clearStaleReplayView();
        }
    }

    @Test
    void replayRechecksQuestionVisibilityAfterDeduplication() {
        WorkbenchDtos.ReplyRequest request = new WorkbenchDtos.ReplyRequest(4L, 20L,
            "重放前撤权", null, List.of());
        WorkbenchDtos.ReplyResultDto first = service.reply(u008, request, "k-revoked", "req_first");
        MessageCommand revokingReplay = (actor, command) -> {
            seed.removeConversationMember(1L, 8L);
            seed.removeConversationMember(4L, 8L);
            return new MessageCommand.Result(seed.message(first.message().id()), true);
        };
        WorkbenchReplyService replayService = new WorkbenchReplyService(store, readModel, messages,
            conversations, revokingReplay, audit, clock);

        assertBusinessError(() -> replayService.reply(u008, request, "k-revoked", "req_replay"),
            ErrorCode.NOT_FOUND);
        assertThat(store.findQuestionReplyByMessageForShare(first.message().id())).isPresent();
        assertThat(store.listQuestionReplies()).hasSize(1);
        assertThat(audit.entries()).hasSize(1);
    }

    @Test
    void invalidConversationQuestionCitedEvidenceAndReplyTargetAreRejected() {
        int messagesBefore = seed.messages().size();
        assertBusinessError(() -> service.reply(u001, new WorkbenchDtos.ReplyRequest(
            4L, null, "非成员发送", null, null), null, "req"), ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, 23L, "隐藏问题", null, null), null, "req"), ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, null, "跨会话证据", null, List.of(814L)), null, "req"), ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, null, "不可见证据", null, List.of(819L)), null, "req"), ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, null, "跨会话引用", 814L, null), null, "req"), ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, null, "不可见引用", 819L, null), null, "req"), ErrorCode.NOT_FOUND);
        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, null, " ", null, null), null, "req"), ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            null, null, "缺少会话", null, null), null, "req"), ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, null, "空幂等键", null, null), " ", "req"), ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, null, "长幂等键", null, null), "k".repeat(129), "req"), ErrorCode.VALIDATION_ERROR);

        assertThat(seed.messages()).hasSize(messagesBefore);
        assertThat(store.listQuestionReplies()).isEmpty();
        assertThat(audit.entries()).isEmpty();
    }

    @Test
    void contextOnlyEvidenceCannotBeCited() {
        WbEvent event = new WbEvent();
        event.setId(903L);
        event.setCode("YS-903");
        event.setTitle("构造：只读背景");
        store.putEvent(event);
        WbEventEvidence evidence = new WbEventEvidence();
        evidence.setEventId(903L);
        evidence.setMessageId(660L);
        evidence.setSummary("只读背景");
        evidence.setUseType("CONTEXT_ONLY");
        evidence.setSortOrder(0);
        store.putEvidence(evidence);

        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, null, "引用只读背景", null, List.of(660L)), null, "req"),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, 20L, "回复引用不能绕过背景限制", 660L, List.of(803L)), null, "req"),
            ErrorCode.VALIDATION_ERROR);
        assertThat(store.listQuestionReplies()).isEmpty();
        assertThat(store.findQuestion(20L).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertThat(seed.messages()).hasSize(11);
        assertThat(audit.entries()).isEmpty();
    }

    @Test
    void replyWithoutQuestionDoesNotChangeAnyQuestionOrWriteQuestionReply() {
        WorkbenchDtos.ReplyResultDto result = service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, null, "普通工作台回复", 803L, List.of(803L)), "k-no-question", "req_test");
        assertThat(result.deduplicated()).isFalse();
        assertThat(result.question()).isNull();
        assertThat(store.listQuestionReplies()).isEmpty();
        assertThat(store.findQuestion(20L).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertThat(audit.entries()).hasSize(1);
        assertThat(audit.entries().get(0).entry().actionType())
            .isEqualTo(AuditAction.WORKBENCH_REPLY_SENT);
    }

    @Test
    void crossConversationQuestionReplyAdvancesOnlyTheBoundQuestionAndReplaysOnce() {
        addOpenQuestion(902L, "Q-902", 2L, List.of(803L));
        WorkbenchDtos.ReplyRequest request = new WorkbenchDtos.ReplyRequest(1L, 20L,
            "三所高校窗口已确认，请按计划复测。", null, List.of(814L));

        WorkbenchDtos.ReplyResultDto first = service.reply(u008, request, "k-cross-session", "req_cross");
        assertThat(first.deduplicated()).isFalse();
        assertThat(first.message().conversationId()).isEqualTo(1L);
        assertThat(first.question().id()).isEqualTo(20L);
        assertThat(first.question().status()).isEqualTo("REPLIED");
        assertThat(store.findQuestion(20L).orElseThrow().getStatus()).isEqualTo("REPLIED");
        assertThat(store.findQuestion(902L).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertThat(store.listQuestionReplies()).singleElement()
            .satisfies(row -> assertThat(row.getQuestionId()).isEqualTo(20L));
        assertThat(store.findQuestion(902L).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertThat(audit.entries()).hasSize(1);

        WorkbenchDtos.ReplyResultDto replay = service.reply(u008, request, "k-cross-session", "req_cross");
        assertThat(replay.deduplicated()).isTrue();
        assertThat(replay.message().id()).isEqualTo(first.message().id());
        assertThat(store.listQuestionReplies()).hasSize(1);
        assertThat(store.findQuestion(20L).orElseThrow().getStatus()).isEqualTo("REPLIED");
        assertThat(store.findQuestion(902L).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertThat(audit.entries()).hasSize(1);
    }

    @Test
    void hiddenParentQuestionCanBeRepliedAndEventMessageLeavesQuestionsUntouched() {
        addOpenQuestion(902L, "Q-902", 2L, List.of(803L));
        WorkbenchDtos.ReplyResultDto hiddenParent = service.reply(u008,
            new WorkbenchDtos.ReplyRequest(4L, 901L, "补充对 Q-901 的答复", null, List.of()),
            "k-hidden-parent", "req_hidden");
        assertThat(hiddenParent.deduplicated()).isFalse();
        assertThat(hiddenParent.question()).isEqualTo(new WorkbenchDtos.QuestionRefDto(
            901L, "Q-901", "构造样例：父事件不可见的问题单", "REPLIED", null));
        assertThat(store.findQuestion(901L).orElseThrow().getStatus()).isEqualTo("REPLIED");
        assertThat(hiddenParent.message().conversationId()).isEqualTo(4L);

        WorkbenchDtos.ReplyResultDto normal = service.reply(u008,
            new WorkbenchDtos.ReplyRequest(4L, null, "事件级普通消息", 803L, List.of(803L)),
            "k-event-message", "req_event");
        assertThat(normal.question()).isNull();
        assertThat(store.findQuestion(20L).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertThat(store.findQuestion(902L).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertThat(store.findQuestionReplyByMessage(normal.message().id())).isEmpty();
        assertThat(service.reply(u008, new WorkbenchDtos.ReplyRequest(
            4L, null, "事件级普通消息", 803L, List.of(803L)),
            "k-event-message", "req_event").deduplicated()).isTrue();
        assertThat(store.listQuestionReplies()).hasSize(1);
        assertThat(audit.entries()).hasSize(2);
    }

    private void addOpenQuestion(long id, String code, long eventId, List<Long> sourceIds) {
        WbQuestionThread question = new WbQuestionThread();
        question.setId(id);
        question.setCode(code);
        question.setEventId(eventId);
        question.setTitle("同事件第二个问题");
        question.setQuestionText("仅绑定的问题应被推进状态。");
        question.setAskedBy(11L);
        question.setAskedAt(LocalDateTime.parse("2026-12-29T09:00:00"));
        question.setSourceConversationId(4L);
        question.setAnchorMessageId(sourceIds.get(0));
        question.setAssigneeId(8L);
        question.setStatus("OPEN");
        question.setKind("咨询");
        question.setTopic("");
        question.setVerifySummary("");
        question.setCreatedAt(LocalDateTime.parse("2026-12-29T09:00:00"));
        question.setUpdatedAt(LocalDateTime.parse("2026-12-29T09:00:00"));
        store.putQuestion(question);
        int order = 0;
        for (Long sourceId : sourceIds) {
            store.putQuestionSource(id, sourceId, order++);
        }
    }

    private static void assertBusinessError(ThrowingCallable callable, ErrorCode code) {
        assertThatThrownBy(callable).isInstanceOfSatisfying(BusinessException.class,
            e -> assertThat(e.code()).isEqualTo(code));
    }
}
