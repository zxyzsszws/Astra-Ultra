package com.astra.workbench.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.MessageQuery;
import com.astra.workbench.api.WorkbenchQueryService;
import com.astra.workbench.store.entity.WbEvent;
import com.astra.workbench.store.entity.WbEventEvidence;
import com.astra.workbench.store.entity.WbQuestionReply;
import com.astra.workbench.store.entity.WbQuestionThread;
import com.astra.workbench.store.entity.WbTask;
import com.astra.workbench.testsupport.InMemoryConversationQuery;
import com.astra.workbench.testsupport.InMemoryMessageQuery;
import com.astra.workbench.testsupport.InMemoryUserDirectoryQuery;
import com.astra.workbench.testsupport.InMemoryWorkbenchStore;
import com.astra.workbench.testsupport.SeedFixture;
import com.astra.workbench.web.dto.WorkbenchDtos;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** Iter 3 query, candidate, overview and discussion visibility tests. */
class WorkbenchIter3ReadModelTest {
    private final SeedFixture seed = SeedFixture.seedSample();
    private final InMemoryWorkbenchStore store = InMemoryWorkbenchStore.fromSeed(seed);
    private final InMemoryMessageQuery messages = new InMemoryMessageQuery(seed);
    private final WorkbenchReadModel readModel = new WorkbenchReadModel(store, messages,
        new InMemoryConversationQuery(seed), new InMemoryUserDirectoryQuery(seed));
    private final CurrentUser u008 = seed.user(8);
    private final CurrentUser u002 = seed.user(2);
    private final CurrentUser admin = seed.user(21);
    private final CurrentUser disabled = seed.user(19);

    @Test
    void quickFiltersIntersectWithSearchAndReturnEveryMatchedId() {
        addQuestion902();
        addTask(3L, "TASK-003", 8L, "ASSIGNED", 803L);
        addTask(4L, "TASK-004", 8L, "COMPLETED", 803L);

        WorkbenchDtos.EventPage awaiting = readModel.listEvents(
            u008, "all", "awaitingReply", null, 1, 20);
        assertThat(awaiting.total()).isEqualTo(2);
        assertThat(awaiting.counts().mine()).isEqualTo(2);
        assertThat(awaiting.counts().other()).isZero();
        assertThat(awaiting.counts().all()).isEqualTo(2);
        assertThat(awaiting.counts().pending()).isEqualTo(2);
        assertThat(awaiting.items()).extracting(WorkbenchDtos.EventSummary::itemId)
            .containsExactly(901L, 2L);
        WorkbenchDtos.EventSummary event2 = awaiting.items().get(1);
        assertThat(event2.matchedQuestionIds()).containsExactly(902L, 20L);
        assertThat(event2.matchedTaskIds()).containsExactly(3L);
        assertThat(awaiting.items().get(0).matchedQuestionIds()).containsExactly(901L);

        WorkbenchDtos.EventPage myTasks = readModel.listEvents(
            u008, "all", "myTasks", null, 1, 20);
        assertThat(myTasks.total()).isEqualTo(1);
        assertThat(myTasks.items().get(0).itemId()).isEqualTo(2L);
        assertThat(myTasks.items().get(0).matchedTaskIds()).containsExactly(3L);
        assertThat(myTasks.counts().pending()).isEqualTo(1);

        WorkbenchDtos.EventPage intersected = readModel.listEvents(
            u008, "mine", "awaitingReply", "Q-902", 1, 20);
        assertThat(intersected.total()).isEqualTo(1);
        assertThat(intersected.items()).extracting(WorkbenchDtos.EventSummary::itemId)
            .containsExactly(2L);
        assertThat(intersected.counts()).isEqualTo(new WorkbenchDtos.Counts(1, 0, 1, 1));

        WorkbenchDtos.WorkbenchDetail detail = readModel.getItem(u008, "event", 2);
        assertThat(detail.tasks()).extracting(WorkbenchDtos.TaskDto::id)
            .containsExactly(4L, 3L, 1L);
        assertThat(detail.tasks()).extracting(WorkbenchDtos.TaskDto::status)
            .containsExactly("COMPLETED", "ASSIGNED", "COMPLETED");
        assertThat(detail.questions()).extracting(WorkbenchDtos.QuestionDto::id)
            .containsExactly(902L, 20L);

        WorkbenchDtos.EventPage paged = readModel.listEvents(
            u008, "other", "awaitingReply", null, 1, 1);
        assertThat(paged.items()).isEmpty();
        assertThat(paged.total()).isZero();
        assertThat(paged.counts()).isEqualTo(new WorkbenchDtos.Counts(2, 0, 2, 2));
    }

    @Test
    void candidateSearchClipsHiddenProgressAndParentEvents() {
        addEvent3();

        WorkbenchDtos.CandidatePage events = readModel.listCandidates(
            u008, "EVENT", "YS-1102", 1, 20);
        assertThat(events.total()).isEqualTo(1);
        assertThat(events.items()).singleElement().satisfies(item -> {
            assertThat(item.type()).isEqualTo("EVENT");
            assertThat(item.id()).isEqualTo(2L);
            assertThat(item.code()).isEqualTo("YS-1102");
            assertThat(item.label()).isEqualTo("高新区产业园三条专线中断");
            assertThat(item.eventId()).isNull();
        });
        assertThat(readModel.listCandidates(u008, "EVENT", "三家企业共四次来电", 1, 20).items())
            .isEmpty();
        assertThat(readModel.listCandidates(
            u008, "EVENT", "监控侧确认接续后正常", 1, 20).items())
            .extracting(WorkbenchDtos.CandidateItem::id).containsExactly(2L);
        assertThat(readModel.listCandidates(u008, "EVENT", "Q-901", 1, 20).items()).isEmpty();

        WorkbenchDtos.CandidatePage questions = readModel.listCandidates(
            u008, "QUESTION", "Q-101", 1, 20);
        assertThat(questions.items()).singleElement().satisfies(item -> {
            assertThat(item.type()).isEqualTo("QUESTION");
            assertThat(item.id()).isEqualTo(20L);
            assertThat(item.eventId()).isEqualTo(2L);
            assertThat(item.label()).isEqualTo("三条专线复测是否完成");
        });
        WorkbenchDtos.CandidatePage masked = readModel.listCandidates(
            u008, "QUESTION", "Q-901", 1, 20);
        assertThat(masked.items()).singleElement()
            .satisfies(item -> assertThat(item.eventId()).isNull());
        WorkbenchDtos.CandidatePage independent = readModel.listCandidates(
            u008, "QUESTION", "Q-105", 1, 20);
        assertThat(independent.items()).singleElement()
            .satisfies(item -> assertThat(item.eventId()).isNull());
        assertThat(readModel.listCandidates(u008, "QUESTION", "Q-104", 1, 20).items()).isEmpty();
        assertThat(readModel.listCandidates(u008, "QUESTION", "Q-901", 99, 20).items()).isEmpty();

        WorkbenchDtos.CandidatePage first = readModel.listCandidates(u008, "EVENT", null, 1, 1);
        WorkbenchDtos.CandidatePage second = readModel.listCandidates(u008, "EVENT", null, 2, 1);
        assertThat(first.total()).isEqualTo(2);
        assertThat(first.items()).hasSize(1);
        assertThat(second.total()).isEqualTo(2);
        assertThat(second.items().get(0).id()).isNotEqualTo(first.items().get(0).id());

        assertBusinessError(() -> readModel.listCandidates(
            u008, "TASK", null, 1, 20), ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> readModel.listCandidates(
            u008, null, null, 1, 20), ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> readModel.listCandidates(
            u008, "EVENT", null, 1, 101), ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> readModel.listCandidates(
            admin, "EVENT", null, 1, 20), ErrorCode.FORBIDDEN);
        assertBusinessError(() -> readModel.listCandidates(
            disabled, "EVENT", null, 1, 20), ErrorCode.FORBIDDEN);
    }

    @Test
    void queryWorkbenchReturnsVisibleEventQuestionAndTaskFacts() {
        addEvent3();
        addQuestion902();
        addTask(3L, "TASK-003", 8L, "ASSIGNED", 803L);
        addTask(4L, "TASK-004", 8L, "COMPLETED", 803L);
        WorkbenchQueryServiceImpl service = new WorkbenchQueryServiceImpl(readModel);

        WorkbenchQueryService.Page events = service.queryWorkbench(u008,
            new WorkbenchQueryService.Criteria("EVENT", "all", null, null, 1, 20));
        assertThat(events.items()).extracting(WorkbenchQueryService.Fact::id)
            .containsExactly(2L, 3L);
        assertThat(events.items()).allMatch(item -> item.type().equals("EVENT")
            && item.eventId() == null);
        assertThat(events.counts()).isEqualTo(new WorkbenchQueryService.Counts(1, 1, 2, 1));

        WorkbenchQueryService.Page questions = service.queryWorkbench(u008,
            new WorkbenchQueryService.Criteria("QUESTION", "all", null, null, 1, 20));
        assertThat(questions.items()).extracting(WorkbenchQueryService.Fact::id)
            .containsExactly(901L, 20L, 902L, 24L);
        assertThat(questions.items().get(0).eventId()).isNull();
        assertThat(questions.items().get(1).eventId()).isEqualTo(2L);
        assertThat(questions.items().get(2).eventId()).isEqualTo(2L);
        assertThat(questions.items().get(3).eventId()).isNull();
        assertThat(questions.counts()).isEqualTo(new WorkbenchQueryService.Counts(4, 0, 4, 3));

        WorkbenchQueryService.Page awaiting = service.queryWorkbench(u008,
            new WorkbenchQueryService.Criteria("QUESTION", "all", "awaitingReply", null, 1, 20));
        assertThat(awaiting.items()).extracting(WorkbenchQueryService.Fact::id)
            .containsExactly(901L, 20L, 902L);
        assertThat(service.queryWorkbench(u008,
            new WorkbenchQueryService.Criteria("QUESTION", "all", "myTasks", null, 1, 20))
            .items()).isEmpty();

        WorkbenchQueryService.Page tasks = service.queryWorkbench(u008,
            new WorkbenchQueryService.Criteria("TASK", "all", null, null, 1, 20));
        assertThat(tasks.items()).extracting(WorkbenchQueryService.Fact::id)
            .containsExactly(3L, 4L, 1L);
        assertThat(tasks.items()).allMatch(item -> item.type().equals("TASK")
            && Long.valueOf(2L).equals(item.eventId()));
        assertThat(tasks.counts()).isEqualTo(new WorkbenchQueryService.Counts(2, 1, 3, 1));

        WorkbenchQueryService.Page myTasks = service.queryWorkbench(u008,
            new WorkbenchQueryService.Criteria("TASK", "all", "myTasks", null, 1, 20));
        assertThat(myTasks.items()).extracting(WorkbenchQueryService.Fact::id)
            .containsExactly(3L);
        assertThat(service.queryWorkbench(u008,
            new WorkbenchQueryService.Criteria("TASK", "all", "awaitingReply", null, 1, 20))
            .items()).isEmpty();
        WorkbenchQueryService.Page otherTasks = service.queryWorkbench(u008,
            new WorkbenchQueryService.Criteria("TASK", "other", null, null, 1, 20));
        assertThat(otherTasks.items()).extracting(WorkbenchQueryService.Fact::id)
            .containsExactly(1L);
        assertThat(otherTasks.total()).isEqualTo(1);
        assertThat(otherTasks.counts()).isEqualTo(new WorkbenchQueryService.Counts(2, 1, 3, 1));
        assertThat(service.queryWorkbench(u008,
            new WorkbenchQueryService.Criteria("TASK", "all", null, "YS-1102", 1, 20))
            .items()).extracting(WorkbenchQueryService.Fact::id).containsExactly(3L, 4L, 1L);

        WorkbenchQueryService.Page second = service.queryWorkbench(u008,
            new WorkbenchQueryService.Criteria("QUESTION", "all", null, null, 2, 2));
        assertThat(second.items()).extracting(WorkbenchQueryService.Fact::id)
            .containsExactly(902L, 24L);
        assertThat(second.total()).isEqualTo(4);

        assertBusinessError(() -> service.queryWorkbench(
            u008, new WorkbenchQueryService.Criteria("TASK", "mine", null, null, 1, 101)),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> service.queryWorkbench(
            u008, new WorkbenchQueryService.Criteria("EVENT", "bad", null, null, 1, 20)),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> service.queryWorkbench(
            u008, new WorkbenchQueryService.Criteria("EVENT", "all", "bad", null, 1, 20)),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> service.queryWorkbench(
            admin, new WorkbenchQueryService.Criteria("EVENT", "all", null, null, 1, 20)),
            ErrorCode.FORBIDDEN);
        assertBusinessError(() -> service.queryWorkbench(
            disabled, new WorkbenchQueryService.Criteria("EVENT", "all", null, null, 1, 20)),
            ErrorCode.FORBIDDEN);
    }

    @Test
    void eventOverviewsShareCountsUpdatedAtAndVisibleRepliesWithDetail() {
        addEvent3();
        addQuestion902();
        addTask(3L, "TASK-003", 8L, "ASSIGNED", 803L);
        addTask(4L, "TASK-004", 8L, "COMPLETED", 803L);
        addReply(1L, 20L, 803L, 11L, "2026-12-29T10:00:00");
        addReply(2L, 20L, 814L, 8L, "2026-12-29T10:01:00");
        addReply(3L, 20L, 819L, 8L, "2026-12-29T10:02:00");
        store.updateQuestionStatus(20L, "OPEN", LocalDateTime.parse("2026-12-29T10:02:00"));

        List<WorkbenchQueryService.EventOverview> cards =
            new WorkbenchQueryServiceImpl(readModel).eventOverviews(
                u008, List.of(3L, 901L, 2L, 999L));
        assertThat(cards).extracting(WorkbenchQueryService.EventOverview::eventId)
            .containsExactly(3L, 2L);
        WorkbenchQueryService.EventOverview card = cards.get(1);
        assertThat(card.code()).isEqualTo("YS-1102");
        assertThat(card.conversationName()).isEqualTo("网络故障应急处置群");
        assertThat(card.ownerName()).isEqualTo("张涛");
        assertThat(card.progressSummary()).isEqualTo("监控侧确认接续后正常，三条专线均通过复测。");
        assertThat(card.nextStep()).isEqualTo("核对第三所高校复测结果");
        assertThat(card.updatedAt()).isEqualTo(OffsetDateTime.parse("2026-12-29T10:01:00+08:00"));
        assertThat(card.questionCount()).isEqualTo(2);
        assertThat(card.replyCount()).isEqualTo(2);
        assertThat(card.taskCount()).isEqualTo(3);
        assertThat(card.completedTaskCount()).isEqualTo(2);
        assertThat(card.awaitingReply()).extracting(WorkbenchQueryService.AwaitingQuestion::id)
            .containsExactly(902L, 20L);

        WorkbenchDtos.EventOverview httpCard = readModel.listEventOverviews(
            u008, List.of(2L)).get(0);
        assertThat(httpCard.updatedAt()).isEqualTo(card.updatedAt());
        assertThat(httpCard.questionCount()).isEqualTo(card.questionCount());
        assertThat(httpCard.replyCount()).isEqualTo(card.replyCount());

        WorkbenchDtos.WorkbenchDetail detail = readModel.getItem(u008, "event", 2);
        assertThat(detail.updatedAt()).isEqualTo(card.updatedAt());
        assertThat(detail.nextStep()).isEqualTo(card.nextStep());
        assertThat(detail.ownerName()).isEqualTo(card.ownerName());
        assertThat(detail.progress().summary()).isEqualTo(card.progressSummary());
        assertThat(detail.questions()).extracting(WorkbenchDtos.QuestionDto::id)
            .containsExactly(902L, 20L);
        WorkbenchDtos.QuestionDto q20 = detail.questions().get(1);
        assertThat(q20.replies()).extracting(WorkbenchDtos.QuestionReplyDto::id)
            .containsExactly(1L, 2L);
        assertThat(q20.replies()).extracting(WorkbenchDtos.QuestionReplyDto::messageId)
            .containsExactly(803L, 814L);
        assertThat(q20.replies()).extracting(WorkbenchDtos.QuestionReplyDto::content)
            .doesNotContain("三家企业共四次来电", "三条线路复测通过，请客户经理分头回访");
        assertThat(detail.tasks()).extracting(WorkbenchDtos.TaskDto::id)
            .containsExactly(4L, 3L, 1L);
        assertThat(detail.tasks().get(0).status()).isEqualTo("COMPLETED");
        assertThat(detail.tasks().get(1).status()).isEqualTo("ASSIGNED");

        WorkbenchQueryService.EventOverview memberCard =
            new WorkbenchQueryServiceImpl(readModel).eventOverviews(u002, List.of(2L)).get(0);
        assertThat(memberCard.replyCount()).isEqualTo(3);
        assertThat(memberCard.updatedAt())
            .isEqualTo(OffsetDateTime.parse("2026-12-29T10:02:00+08:00"));
        assertThat(memberCard.conversationName()).isEqualTo("政企客户服务保障群");

        WorkbenchQueryService.EventOverview event3 = cards.get(0);
        assertThat(event3.questionCount()).isZero();
        assertThat(event3.replyCount()).isZero();
        assertThat(event3.taskCount()).isZero();
        assertThat(event3.completedTaskCount()).isZero();
        assertThat(event3.ownerName()).isEqualTo("待核实");
        assertThat(event3.conversationName()).isEqualTo("传输维护协同群");
    }

    @Test
    void progressUsesDatedFactsOnlyWhileEvidenceRetainsBackgroundAndEmptySummaries() {
        addEvent3();
        addEvidence(101, 660, "结果", "早期结果", "NORMAL");
        addEvidence(102, 814, "进展或结果", "  ", "NORMAL");
        addEvidence(103, 586, "进展", "只读记录", "CONTEXT_ONLY");
        addEvidence(104, 629, "建议", "尚未执行", "NORMAL");
        addEvidence(105, 819, "进展", "不可见记录", "NORMAL");
        var detail = readModel.getItem(u008, "event", 3);
        assertThat(detail.progress().messageIds()).containsExactly(660L, 803L);
        assertThat(detail.progress().summary()).isEqualTo("龙湖核心告警。");
        assertThat(detail.progress().evidenceTime()).isEqualTo(seed.message(803).sentAt());
        assertThat(detail.evidence()).extracting(WorkbenchDtos.EventEvidenceDto::messageId)
            .containsExactly(814L, 803L, 660L, 629L, 586L);
        assertThat(detail.evidence().get(0).summary()).isBlank();
        seed.removeConversationMember(4, 8);
        var remaining = readModel.getItem(u008, "event", 3);
        assertThat(remaining.progress()).isEqualTo(new WorkbenchDtos.WorkbenchProgress("", null, List.of()));
        assertThat(readModel.eventOverviews(u008, List.of(3L)).get(0).progressSummary()).isEmpty();
    }

    @Test
    void evidenceTiesUseEvidenceIdInBothDirections() {
        var message = seed.message(803);
        seed.putMessage(new MessageQuery.Message(700L, "MA000700", 4L, message.senderId(),
            message.senderName(), "同刻记录", message.sentAt(), null, Set.of()));
        addEvent3();
        addEvidence(110, 700, "进展", "同刻记录", "NORMAL");
        var detail = readModel.getItem(u008, "event", 3);
        assertThat(detail.evidence()).extracting(WorkbenchDtos.EventEvidenceDto::messageId)
            .containsExactly(700L, 803L);
        assertThat(detail.progress().messageIds()).containsExactly(803L, 700L);
    }

    @Test
    void sharedSourcesAndCrossConversationRepliesAreRecheckedAfterRevocation() {
        addReply(1, 20, 814, 5, "2026-12-30T12:00:00");
        addReply(2, 20, 803, 11, "2026-12-29T10:00:00");
        var detail = readModel.getItem(u008, "question", 20);
        assertThat(detail.sources()).extracting(WorkbenchDtos.SourceMessageRef::id)
            .containsExactly(803L, 814L);
        seed.removeConversationMember(1, 8);
        var clipped = readModel.getItem(u008, "question", 20);
        assertThat(clipped.sources()).extracting(WorkbenchDtos.SourceMessageRef::id).containsExactly(803L);
        assertThat(clipped.questions().get(0).replies()).extracting(WorkbenchDtos.QuestionReplyDto::messageId)
            .containsExactly(803L);
        assertThat(readModel.requireQuestion(u008, 20).sourceMessageIds()).containsExactly(803L);
        seed.removeConversationMember(4, 8);
        assertBusinessError(() -> readModel.getItem(u008, "question", 20), ErrorCode.NOT_FOUND);
        assertThat(readModel.eventOverviews(u008, List.of(2L))).isEmpty();
    }

    @Test
    void detailAndConversationUseTheirOwnQuestionOrderAndChronologicalReplies() {
        var older = store.findQuestion(24L).orElseThrow();
        older.setEventId(2L);
        older.setAskedAt(LocalDateTime.parse("2026-11-01T00:00:00"));
        store.putQuestion(older);
        addReply(7, 20, 660, 11, "2026-12-29T10:01:00");
        addReply(8, 20, 803, 11, "2026-12-29T10:00:00");
        var detail = readModel.getItem(u008, "event", 2);
        assertThat(detail.questions()).extracting(WorkbenchDtos.QuestionDto::id).containsExactly(20L, 24L);
        assertThat(detail.questions().get(0).replies()).extracting(WorkbenchDtos.QuestionReplyDto::messageId)
            .containsExactly(803L, 660L);
        var questions = readModel.listConversationQuestions(u008, 4, 1, 2).items();
        assertThat(questions).extracting(WorkbenchDtos.ConversationQuestionItem::id).containsExactly(24L, 20L);
        assertThat(questions.get(1).replyMessageIds()).containsExactly(803L, 660L);
    }

    @Test
    void visibleQuestionUpdateCountsButAHiddenReplyCannotAdvanceTheCard() {
        var updated = LocalDateTime.parse("2026-12-30T08:00:00");
        store.updateQuestionStatus(20L, "REOPENED", updated);
        var card = readModel.eventOverviews(u008, List.of(2L)).get(0);
        assertThat(card.updatedAt()).isEqualTo(WorkbenchSupport.toOffset(updated));
        assertThat(readModel.getItem(u008, "event", 2).updatedAt()).isEqualTo(card.updatedAt());
        addReply(1, 20, 819, 2, "2026-12-31T08:00:00");
        store.updateQuestionStatus(20L, "REPLIED", updated.plusDays(1));
        assertThat(readModel.eventOverviews(u008, List.of(2L)).get(0).updatedAt())
            .isBefore(WorkbenchSupport.toOffset(updated.plusDays(1)));
    }

    private void addEvidence(long id, long messageId, String kind, String summary, String useType) {
        WbEventEvidence evidence = new WbEventEvidence();
        evidence.setId(id);
        evidence.setEventId(3L);
        evidence.setMessageId(messageId);
        evidence.setKind(kind);
        evidence.setSummary(summary);
        evidence.setUseType(useType);
        evidence.setSortOrder((int) id);
        store.putEvidence(evidence);
    }

    @Test
    void eventOverviewBatchEnforcesOneToTwentyUniqueIdsAndPermissions() {
        List<Long> twenty = new ArrayList<>();
        twenty.add(2L);
        for (long id = 100L; id < 119L; id++) {
            twenty.add(id);
        }
        assertThat(readModel.eventOverviews(u008, twenty))
            .extracting(WorkbenchQueryService.EventOverview::eventId)
            .containsExactly(2L);
        List<Long> twentyOne = new ArrayList<>(twenty);
        twentyOne.add(119L);

        assertBusinessError(() -> readModel.eventOverviews(u008, List.of()),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> readModel.eventOverviews(u008, twentyOne),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> readModel.eventOverviews(u008, List.of(2L, 2L)),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> readModel.eventOverviews(u008, List.of(0L)),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> readModel.eventOverviews(u008, null),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> readModel.eventOverviews(admin, List.of(2L)),
            ErrorCode.FORBIDDEN);
        assertBusinessError(() -> readModel.eventOverviews(disabled, List.of(2L)),
            ErrorCode.FORBIDDEN);
        assertThat(readModel.eventOverviews(u008, List.of(901L, 999L))).isEmpty();
    }

    private void addEvent3() {
        WbEvent event = new WbEvent();
        event.setId(3L);
        event.setCode("YS-1103");
        event.setTitle("龙湖核心交换设备异常");
        event.setState("");
        event.setCreatedAt(LocalDateTime.parse("2026-11-03T09:00:00"));
        event.setUpdatedAt(LocalDateTime.parse("2026-11-03T09:00:00"));
        store.putEvent(event);
        WbEventEvidence evidence = new WbEventEvidence();
        evidence.setEventId(3L);
        evidence.setMessageId(803L);
        evidence.setSummary("龙湖核心告警。");
        evidence.setStage("排查中");
        evidence.setKind("进展");
        evidence.setUseType("NORMAL");
        evidence.setSortOrder(0);
        store.putEvidence(evidence);
    }

    private void addQuestion902() {
        WbQuestionThread question = new WbQuestionThread();
        question.setId(902L);
        question.setCode("Q-902");
        question.setEventId(2L);
        question.setTitle("第三所高校复测窗口");
        question.setQuestionText("第三所高校今晚的复测窗口是否确认？");
        question.setAskedBy(11L);
        question.setAskedAt(LocalDateTime.parse("2026-12-29T09:00:00"));
        question.setSourceConversationId(4L);
        question.setAnchorMessageId(803L);
        question.setAssigneeId(8L);
        question.setStatus("OPEN");
        question.setKind("咨询");
        question.setTopic("");
        question.setVerifySummary("");
        question.setCreatedAt(LocalDateTime.parse("2026-12-29T09:00:00"));
        question.setUpdatedAt(LocalDateTime.parse("2026-12-29T09:00:00"));
        store.putQuestion(question);
        store.putQuestionSource(902L, 803L, 0);
    }

    private void addTask(long id, String code, long ownerId, String status, long sourceMessageId) {
        WbTask task = new WbTask();
        task.setId(id);
        task.setCode(code);
        task.setEventId(2L);
        task.setTaskText(id == 3L ? "核对第三所高校复测结果" : "完成第三所高校复测");
        task.setOwnerId(ownerId);
        task.setStatus(status);
        task.setDueText("");
        task.setCreatedBy(8L);
        task.setCreatedAt(LocalDateTime.parse("2026-11-03T09:00:00"));
        task.setUpdatedAt(LocalDateTime.parse("2026-11-03T09:00:00"));
        if ("COMPLETED".equals(status)) {
            task.setCompletedAt(LocalDateTime.parse("2026-11-03T12:00:00"));
        }
        store.putTask(task);
        store.putTaskSource(id, sourceMessageId, 0);
    }

    private void addReply(long id, long questionId, long messageId, long repliedBy,
                          String createdAt) {
        WbQuestionReply reply = new WbQuestionReply();
        reply.setId(id);
        reply.setQuestionId(questionId);
        reply.setMessageId(messageId);
        reply.setRepliedBy(repliedBy);
        reply.setCreatedAt(LocalDateTime.parse(createdAt));
        store.putQuestionReply(reply);
    }

    private static void assertBusinessError(ThrowingCallable callable, ErrorCode code) {
        assertThatThrownBy(callable).isInstanceOfSatisfying(BusinessException.class,
            e -> assertThat(e.code()).isEqualTo(code));
    }
}
