package com.astra.workbench.api;

import com.astra.common.security.CurrentUser;
import java.time.OffsetDateTime;
import java.util.List;

public interface WorkbenchQueryService {
  record Question(long id, String code, String title, String questionText, Long eventId,
                  Long assigneeId, String status, List<Long> sourceMessageIds) {}

  record Task(long id, String code, String text, Long ownerId, String status, String dueText,
              List<Long> sourceMessageIds) {}

  record Event(long id, String code, String title, String progressSummary, String nextStep,
               List<Question> questions, List<Task> tasks, List<Long> evidenceMessageIds) {}

  /**
   * Agent-facing criteria. {@code type} is EVENT, QUESTION or TASK; {@code filter} defaults to
   * mine; {@code quickFilter} is optional; page/pageSize follow the workbench 1..100 page size
   * limit. The service always supplies visibility from {@code actor}.
   */
  record Criteria(String type, String filter, String quickFilter, String q, int page, int pageSize) {}

  /**
   * One authorized workbench fact. TASK always carries a visible parent eventId. QUESTION carries
   * the parent eventId only while that event is visible, otherwise null. EVENT carries null.
   */
  record Fact(String type, long id, String code, Long eventId, String title, String status) {}

  /** Counts after visibility, keyword and quickFilter, before category and pagination. */
  record Counts(int mine, int other, int all, int pending) {}

  /**
   * Type-scoped page; items and total are after the category filter, while counts are before it.
   */
  record Page(List<Fact> items, int page, int pageSize, long total, Counts counts) {
    public Page {
      items = items == null ? List.of() : List.copyOf(items);
    }
  }

  record AwaitingQuestion(long id, String title) {}

  /**
   * Authorized event overview. Every count, owner, next step, source and updatedAt is calculated
   * from the same visible data as the event detail.
   */
  record EventOverview(long eventId, String code, String title, String conversationName,
                       String ownerName, String progressSummary, String nextStep,
                       OffsetDateTime updatedAt, int questionCount, int replyCount, int taskCount,
                       int completedTaskCount, List<AwaitingQuestion> awaitingReply) {
    public EventOverview {
      awaitingReply = awaitingReply == null ? List.of() : List.copyOf(awaitingReply);
    }
  }

  /** Only visible data, excluding private personal to-dos. */
  Event analyzeEvent(CurrentUser actor, long eventId);

  Question requireQuestion(CurrentUser actor, long questionId);

  /**
   * Generic Agent query over visible EVENT/QUESTION/TASK facts. Implementations reuse workbench
   * filtering, ordering, visibility clipping and counts. A missing implementation fails closed so
   * existing test doubles remain source-compatible.
   */
  default Page queryWorkbench(CurrentUser actor, Criteria criteria) {
    throw new UnsupportedOperationException("queryWorkbench is only available on the production service");
  }

  /**
   * Batch event overviews for 1..20 unique event ids, returned in input order and clipped to the
   * visible subset. Missing or invisible ids are omitted.
   */
  default List<EventOverview> eventOverviews(CurrentUser actor, List<Long> eventIds) {
    throw new UnsupportedOperationException("eventOverviews is only available on the production service");
  }
}
