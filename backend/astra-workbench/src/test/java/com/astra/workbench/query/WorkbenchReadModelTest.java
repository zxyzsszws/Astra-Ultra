package com.astra.workbench.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.workbench.api.WorkbenchQueryService;
import com.astra.workbench.store.entity.WbEvent;
import com.astra.workbench.store.entity.WbEventEvidence;
import com.astra.workbench.store.entity.WbQuestionReply;
import com.astra.workbench.testsupport.InMemoryConversationQuery;
import com.astra.workbench.testsupport.InMemoryMessageQuery;
import com.astra.workbench.testsupport.InMemoryUserDirectoryQuery;
import com.astra.workbench.testsupport.InMemoryWorkbenchStore;
import com.astra.workbench.testsupport.SeedFixture;
import com.astra.workbench.web.dto.WorkbenchDtos;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** Production read-model tests anchored on U008, conversation 4, message 803, event 2, question 20. */
class WorkbenchReadModelTest {
    private final SeedFixture seed = SeedFixture.seedSample();
    private final InMemoryWorkbenchStore store = InMemoryWorkbenchStore.fromSeed(seed);
    private final InMemoryMessageQuery messages = new InMemoryMessageQuery(seed);
    private final WorkbenchReadModel readModel = new WorkbenchReadModel(store, messages,
        new InMemoryConversationQuery(seed), new InMemoryUserDirectoryQuery(seed));
    private final CurrentUser u008 = seed.user(8);
    private final CurrentUser u002 = seed.user(2);
    private final CurrentUser u001 = seed.user(1);
    private final CurrentUser admin = seed.user(21);
    private final CurrentUser disabled = seed.user(19);

    @Test
    void analyzeEvent2AndRequireQuestionMatchAgentPortSamples() {
        WorkbenchQueryService.Event event = readModel.analyzeEvent(u008, 2);
        assertThat(event.code()).isEqualTo("YS-1102");
        assertThat(event.evidenceMessageIds()).containsExactly(660L, 803L, 814L);
        assertThat(event.progressSummary())
            .isEqualTo("监控侧确认接续后正常，三条专线均通过复测。");
        assertThat(event.progressSummary())
            .doesNotContain("三家企业共四次来电", "已安排客户经理逐家回访", "仅隐藏会话可见");
        assertThat(event.nextStep()).isEqualTo("三条专线复测是否完成");
        assertThat(event.questions()).hasSize(1);
        WorkbenchQueryService.Question question = event.questions().get(0);
        assertThat(question.id()).isEqualTo(20);
        assertThat(question.code()).isEqualTo("Q-101");
        assertThat(question.eventId()).isEqualTo(2L);
        assertThat(question.assigneeId()).isEqualTo(8L);
        assertThat(question.status()).isEqualTo("OPEN");
        assertThat(question.sourceMessageIds()).containsExactly(803L, 814L);
        assertThat(event.tasks()).hasSize(1);
        assertThat(event.tasks().get(0).id()).isEqualTo(1);
        assertThat(event.tasks().get(0).dueText()).isEmpty();
        assertThat(event.tasks().get(0).sourceMessageIds()).containsExactly(586L, 660L);

        WorkbenchQueryService.Question q20 = readModel.requireQuestion(u008, 20);
        assertThat(q20.questionText()).isEqualTo("客户在等，三条都复测了吗？");
        assertThat(q20.eventId()).isEqualTo(2L);
        assertThat(q20.sourceMessageIds()).containsExactly(803L, 814L);
        WorkbenchQueryService.Question q24 = readModel.requireQuestion(u008, 24);
        assertThat(q24.code()).isEqualTo("Q-105");
        assertThat(q24.eventId()).isNull();
        assertThat(q24.sourceMessageIds()).containsExactly(803L);
        assertThat(readModel.requireQuestion(u002, 23).sourceMessageIds()).containsExactly(189L);
        assertBusinessError(() -> readModel.requireQuestion(u008, 23), ErrorCode.NOT_FOUND);

        WorkbenchQueryService.Question masked = readModel.requireQuestion(u008, 901);
        assertThat(masked.eventId()).isNull();
        assertThat(masked.sourceMessageIds()).isEmpty();
        assertBusinessError(() -> readModel.analyzeEvent(u008, 901), ErrorCode.NOT_FOUND);
        WorkbenchQueryService.Event event901 = readModel.analyzeEvent(u002, 901);
        assertThat(event901.evidenceMessageIds()).containsExactly(819L);
        assertThat(event901.questions()).isEmpty();
        assertBusinessError(() -> readModel.requireQuestion(u002, 901), ErrorCode.NOT_FOUND);
        assertBusinessError(() -> readModel.requireQuestion(u008, 9999), ErrorCode.NOT_FOUND);
        assertBusinessError(() -> readModel.analyzeEvent(admin, 2), ErrorCode.FORBIDDEN);
        assertBusinessError(() -> readModel.analyzeEvent(disabled, 2), ErrorCode.FORBIDDEN);
    }

    @Test
    void listEventsCountsFiltersSearchAndPagination() {
        addOtherVisibleEvent();
        WorkbenchDtos.EventPage all = readModel.listEvents(u008, "all", null, 1, 20);
        assertThat(all.items()).extracting("itemType", "itemId").containsExactly(
            org.assertj.core.groups.Tuple.tuple("question", 901L),
            org.assertj.core.groups.Tuple.tuple("event", 2L),
            org.assertj.core.groups.Tuple.tuple("question", 24L),
            org.assertj.core.groups.Tuple.tuple("event", 3L));
        assertThat(all.total()).isEqualTo(4);
        assertThat(all.counts().mine()).isEqualTo(3);
        assertThat(all.counts().other()).isEqualTo(1);
        assertThat(all.counts().all()).isEqualTo(all.counts().mine() + all.counts().other());
        assertThat(all.counts().pending()).isEqualTo(2);

        WorkbenchDtos.EventSummary event2 = all.items().get(1);
        assertThat(event2.code()).isEqualTo("YS-1102");
        assertThat(event2.pending()).isTrue();
        assertThat(event2.pendingTags()).containsExactly("等我答");
        assertThat(event2.progressSummary()).isEqualTo("监控侧确认接续后正常，三条专线均通过复测。");
        assertThat(event2.nextStep()).isEqualTo("三条专线复测是否完成");
        assertThat(event2.ownerName()).isEqualTo("张涛");
        assertThat(event2.evidenceTime()).isEqualTo(
            OffsetDateTime.parse("2026-11-03T11:28:00+08:00"));
        assertThat(event2.related()).isTrue();

        WorkbenchDtos.EventPage mine = readModel.listEvents(u008, "mine", null, 1, 20);
        assertThat(mine.items()).extracting(WorkbenchDtos.EventSummary::itemId)
            .containsExactly(901L, 2L, 24L);
        assertThat(mine.total()).isEqualTo(3);
        WorkbenchDtos.EventPage other = readModel.listEvents(u008, "other", null, 1, 20);
        assertThat(other.items()).extracting(WorkbenchDtos.EventSummary::itemId)
            .containsExactly(3L);
        assertThat(other.total()).isEqualTo(1);

        WorkbenchDtos.EventPage page2 = readModel.listEvents(u008, "all", null, 2, 2);
        assertThat(page2.items()).extracting(WorkbenchDtos.EventSummary::itemId)
            .containsExactly(24L, 3L);
        assertThat(page2.total()).isEqualTo(4);

        WorkbenchDtos.EventPage search = readModel.listEvents(u008, "all", "ys-1102", 1, 20);
        assertThat(search.items()).extracting(WorkbenchDtos.EventSummary::itemId).containsExactly(2L);
        assertThat(search.total()).isEqualTo(1);

        WorkbenchDtos.EventPage hiddenText = readModel.listEvents(u008, "all", "三家企业共四次来电", 1, 20);
        assertThat(hiddenText.items()).isEmpty();
        assertThat(hiddenText.total()).isZero();
        assertThat(hiddenText.counts().all()).isZero();

        WorkbenchDtos.EventPage hiddenTask = readModel.listEvents(u008, "all", "TASK-002", 1, 20);
        assertThat(hiddenTask.items()).isEmpty();

        WorkbenchDtos.EventPage visibleMessageCode = readModel.listEvents(u008, "all", "MA000803", 1, 20);
        assertThat(visibleMessageCode.items()).extracting(WorkbenchDtos.EventSummary::itemId)
            .containsExactly(2L, 24L, 3L);

        WorkbenchDtos.EventPage emptyPage = readModel.listEvents(u008, "all", null, 99, 20);
        assertThat(emptyPage.items()).isEmpty();
        assertThat(emptyPage.total()).isEqualTo(4);

        assertBusinessError(() -> readModel.listEvents(u008, "bad", null, 1, 20),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> readModel.listEvents(u008, "all", null, 0, 20),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> readModel.listEvents(u008, "all", null, 1, 101),
            ErrorCode.VALIDATION_ERROR);
        assertBusinessError(() -> readModel.listEvents(u008, "all", "x".repeat(101), 1, 20),
            ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void eventDetailClipsEvidenceQuestionsTasksAndBuildsSources() {
        WorkbenchDtos.WorkbenchDetail detail = readModel.getItem(u008, "event", 2);
        assertThat(detail.itemType()).isEqualTo("event");
        assertThat(detail.itemId()).isEqualTo(2L);
        assertThat(detail.eventId()).isEqualTo(2L);
        assertThat(detail.code()).isEqualTo("YS-1102");
        assertThat(detail.title()).isEqualTo("高新区产业园三条专线中断");
        assertThat(detail.state()).isEmpty();
        assertThat(detail.pendingTags()).containsExactly("等我答");
        assertThat(detail.related()).isTrue();
        assertThat(detail.nextStep()).isEqualTo("三条专线复测是否完成");
        assertThat(detail.ownerName()).isEqualTo("张涛");
        assertThat(detail.progress().summary())
            .isEqualTo("监控侧确认接续后正常，三条专线均通过复测。");
        assertThat(detail.progress().evidenceTime())
            .isEqualTo(OffsetDateTime.parse("2026-11-03T11:28:00+08:00"));
        assertThat(detail.progress().messageIds()).containsExactly(803L, 814L);

        assertThat(detail.evidence()).hasSize(3);
        assertThat(detail.evidence()).extracting(WorkbenchDtos.EventEvidenceDto::messageId)
            .containsExactly(814L, 803L, 660L);
        assertThat(detail.evidence()).extracting(WorkbenchDtos.EventEvidenceDto::messageId)
            .doesNotContain(532L, 809L, 819L);
        WorkbenchDtos.EventEvidenceDto evidence814 = detail.evidence().get(0);
        assertThat(evidence814.messageCode()).isEqualTo("MA000814");
        assertThat(evidence814.conversationId()).isEqualTo(1L);
        assertThat(evidence814.conversationName()).isEqualTo("网络故障应急处置群");
        assertThat(evidence814.summary()).contains("三条专线均通过复测");
        assertThat(evidence814.useType()).isEqualTo("NORMAL");

        assertThat(detail.questions()).hasSize(1);
        WorkbenchDtos.QuestionDto q = detail.questions().get(0);
        assertThat(q.id()).isEqualTo(20L);
        assertThat(q.code()).isEqualTo("Q-101");
        assertThat(q.eventId()).isEqualTo(2L);
        assertThat(q.eventCode()).isEqualTo("YS-1102");
        assertThat(q.askedBy()).isEqualTo(new WorkbenchDtos.UserBrief(11L, "黄博"));
        assertThat(q.askedAt()).isEqualTo(OffsetDateTime.parse("2026-11-03T11:19:00+08:00"));
        assertThat(q.assignee()).isEqualTo(new WorkbenchDtos.UserBrief(8L, "张涛"));
        assertThat(q.status()).isEqualTo("OPEN");
        assertThat(q.sourceMessageIds()).containsExactly(803L, 814L);
        assertThat(q.replies()).isEmpty();

        assertThat(detail.tasks()).hasSize(1);
        WorkbenchDtos.TaskDto task = detail.tasks().get(0);
        assertThat(task.id()).isEqualTo(1L);
        assertThat(task.code()).isEqualTo("TASK-001");
        assertThat(task.owner()).isEqualTo(new WorkbenchDtos.UserBrief(11L, "黄博"));
        assertThat(task.sourceMessageIds()).containsExactly(586L, 660L);
        assertThat(task.personalTodo()).isNull();

        assertThat(detail.sources()).extracting(WorkbenchDtos.SourceMessageRef::id)
            .containsExactly(586L, 660L, 803L, 814L);
        assertThat(detail.sources().get(2).code()).isEqualTo("MA000803");

        WorkbenchDtos.WorkbenchDetail otherActor = readModel.getItem(u002, "event", 2);
        assertThat(otherActor.related()).isFalse();
        assertThat(otherActor.pendingTags()).isEmpty();
        assertThat(otherActor.evidence()).hasSize(6);
        assertThat(otherActor.tasks()).extracting(WorkbenchDtos.TaskDto::id).containsExactly(2L, 1L);
        assertThat(otherActor.questions().get(0).sourceMessageIds()).containsExactly(803L, 814L, 819L);
    }

    @Test
    void questionDetailHandlesIndependentAndHiddenParentEvents() {
        WorkbenchDtos.WorkbenchDetail independent = readModel.getItem(u008, "question", 24);
        assertThat(independent.itemType()).isEqualTo("question");
        assertThat(independent.itemId()).isEqualTo(24L);
        assertThat(independent.eventId()).isNull();
        assertThat(independent.code()).isEqualTo("Q-105");
        assertThat(independent.title()).isEqualTo("监控日报与明细条数不一致");
        assertThat(independent.pendingTags()).isEmpty();
        assertThat(independent.related()).isTrue();
        assertThat(independent.ownerName()).isEqualTo("张涛");
        assertThat(independent.nextStep()).isEqualTo("待确认");
        assertThat(independent.progress().summary()).isEqualTo("监控日报汇总和明细差了十几条，是不是刷新时点不同？");
        assertThat(independent.progress().messageIds()).containsExactly(803L);
        assertThat(independent.sources()).extracting(WorkbenchDtos.SourceMessageRef::id)
            .containsExactly(803L);
        assertThat(independent.questions()).hasSize(1);
        assertThat(independent.questions().get(0).eventId()).isNull();
        assertThat(independent.questions().get(0).eventCode()).isNull();
        assertThat(independent.tasks()).isEmpty();
        assertThat(independent.evidence()).isEmpty();

        WorkbenchDtos.WorkbenchDetail hiddenParent = readModel.getItem(u008, "question", 901);
        assertThat(hiddenParent.eventId()).isNull();
        assertThat(hiddenParent.code()).isEqualTo("Q-901");
        assertThat(hiddenParent.pendingTags()).containsExactly("等我答");
        assertThat(hiddenParent.questions().get(0).eventId()).isNull();
        assertThat(hiddenParent.questions().get(0).eventCode()).isNull();
        assertThat(hiddenParent.progress().messageIds()).isEmpty();
        assertThat(hiddenParent.progress().evidenceTime())
            .isEqualTo(OffsetDateTime.parse("2026-12-29T10:00:00+08:00"));

        assertBusinessError(() -> readModel.getItem(u008, "question", 23), ErrorCode.NOT_FOUND);
        assertBusinessError(() -> readModel.getItem(u008, "event", 901), ErrorCode.NOT_FOUND);
        assertBusinessError(() -> readModel.getItem(u008, "item", 2), ErrorCode.VALIDATION_ERROR);

        WorkbenchDtos.WorkbenchDetail event901 = readModel.getItem(u002, "event", 901);
        assertThat(event901.evidence()).hasSize(1);
        assertThat(event901.evidence().get(0).conversationName()).isEqualTo("政企客户服务保障群");
        assertThat(event901.questions()).isEmpty();
    }

    @Test
    void conversationQuestionsShowVisibleQuestionsAndOnlyThisConversationReplies() {
        WorkbenchDtos.ConversationQuestionPage baseline =
            readModel.listConversationQuestions(u008, 4, 1, 20);
        assertThat(baseline.items()).extracting(WorkbenchDtos.ConversationQuestionItem::id)
            .containsExactly(24L, 20L);
        assertThat(baseline.items().get(0).eventId()).isNull();
        assertThat(baseline.items().get(1).eventId()).isEqualTo(2L);
        assertThat(baseline.total()).isEqualTo(2);

        WbQuestionReply inConversation4 = reply(20, 660);
        WbQuestionReply inConversation1 = reply(20, 814);
        WbQuestionReply otherConversationVisible = reply(20, 803);
        store.putQuestionReply(inConversation4);
        store.putQuestionReply(inConversation1);
        store.putQuestionReply(otherConversationVisible);

        WorkbenchDtos.ConversationQuestionPage conv4 =
            readModel.listConversationQuestions(u008, 4, 1, 20);
        assertThat(conv4.items().get(1).id()).isEqualTo(20L);
        assertThat(conv4.items().get(1).replyMessageIds()).containsExactly(660L, 803L);

        WorkbenchDtos.ConversationQuestionPage conv1 =
            readModel.listConversationQuestions(u008, 1, 1, 20);
        assertThat(conv1.items()).extracting(WorkbenchDtos.ConversationQuestionItem::id)
            .containsExactly(20L);
        assertThat(conv1.items().get(0).replyMessageIds()).containsExactly(814L);

        assertBusinessError(() -> readModel.listConversationQuestions(u001, 4, 1, 20),
            ErrorCode.NOT_FOUND);
        assertBusinessError(() -> readModel.listConversationQuestions(admin, 4, 1, 20),
            ErrorCode.FORBIDDEN);
        assertBusinessError(() -> readModel.listConversationQuestions(u008, 4, 0, 20),
            ErrorCode.VALIDATION_ERROR);
    }

    private WbQuestionReply reply(long questionId, long messageId) {
        WbQuestionReply row = new WbQuestionReply();
        row.setQuestionId(questionId);
        row.setMessageId(messageId);
        row.setRepliedBy(8L);
        row.setCreatedAt(LocalDateTime.parse("2026-12-29T10:00:00"));
        return row;
    }

    private void addOtherVisibleEvent() {
        WbEvent event = new WbEvent();
        event.setId(3L);
        event.setCode("YS-1103");
        event.setTitle("龙湖核心交换设备异常");
        event.setState("");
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

    private static void assertBusinessError(ThrowingCallable callable, ErrorCode code) {
        assertThatThrownBy(callable).isInstanceOfSatisfying(BusinessException.class,
            e -> assertThat(e.code()).isEqualTo(code));
    }
}
