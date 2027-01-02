package com.astra.workbench.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** HTTP request/response records kept in sync with docs/openapi.yaml (Workbench schemas). */
public final class WorkbenchDtos {
    public static final String ITEM_EVENT = "event";
    public static final String ITEM_QUESTION = "question";

    private WorkbenchDtos() {
    }

    public record UserBrief(long id, String name) {}

    public record Counts(int mine, int other, int all, int pending) {}

    public record EventSummary(String itemType, long itemId, String code, String title, boolean pending,
                               List<String> pendingTags, String progressSummary, String nextStep,
                               String ownerName, OffsetDateTime evidenceTime, boolean related,
                               List<Long> matchedQuestionIds, List<Long> matchedTaskIds) {}

    public record EventPage(List<EventSummary> items, int page, int pageSize, long total, Counts counts) {}

    public record CandidateItem(String type, long id, String code, String label,
                                @JsonInclude(JsonInclude.Include.NON_NULL) Long eventId,
                                @JsonInclude(JsonInclude.Include.NON_NULL) Long conversationId,
                                @JsonInclude(JsonInclude.Include.NON_NULL) String conversationName,
                                @JsonInclude(JsonInclude.Include.NON_NULL) String senderName,
                                @JsonInclude(JsonInclude.Include.NON_NULL) OffsetDateTime sentAt) {}

    public record CandidatePage(List<CandidateItem> items, int page, int pageSize, long total) {}

    public record ConversationQuestionItem(long id, String code, String title, String status, Long eventId,
                                           List<Long> replyMessageIds) {}

    public record ConversationQuestionPage(List<ConversationQuestionItem> items, int page, int pageSize,
                                           long total) {}

    public record QuestionRefDto(long id, String code, String title, String status, Long eventId) {}

    public record QuestionReplyDto(long id, long messageId, UserBrief repliedBy, String content,
                                   OffsetDateTime createdAt) {}

    public record QuestionDto(long id, String code, Long eventId, String eventCode, String title,
                              String questionText, UserBrief askedBy, OffsetDateTime askedAt,
                              UserBrief assignee, String status, String kind, String topic,
                              List<Long> sourceMessageIds, List<QuestionReplyDto> replies,
                              OffsetDateTime resolvedAt, String verifySummary) {}

    public record PersonalTodoDto(long id, long userId, long taskId, String text, LocalDate dueDate,
                                  OffsetDateTime createdAt, OffsetDateTime updatedAt) {}

    public record TaskDto(long id, String code, long eventId, String text, UserBrief owner,
                          String status, String dueText, OffsetDateTime completedAt,
                          List<Long> sourceMessageIds, PersonalTodoDto personalTodo) {}

    public record SourceMessageRef(long id, String code, long conversationId,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) OffsetDateTime sentAt,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) String conversationName,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) String senderName) {}

    public record WorkbenchProgress(String summary, OffsetDateTime evidenceTime, List<Long> messageIds) {}

    public record EventEvidenceDto(long id, long messageId, String messageCode, long conversationId,
                                   String conversationName, long senderId, String senderName,
                                   OffsetDateTime sentAt, String summary, String stage, String kind,
                                   String useType) {}

    public record WorkbenchDetail(String itemType, long itemId, Long eventId, String code, String title,
                                  String state,
                                  @JsonInclude(JsonInclude.Include.NON_NULL) OffsetDateTime updatedAt,
                                  List<String> pendingTags,
                                  List<SourceMessageRef> sources, WorkbenchProgress progress,
                                  String nextStep, String ownerName, boolean related,
                                  List<QuestionDto> questions, List<TaskDto> tasks,
                                  List<EventEvidenceDto> evidence) {}

    public record AwaitingQuestion(long id, String title) {}

    public record EventOverview(long eventId, String code, String title,
                                @JsonInclude(JsonInclude.Include.NON_NULL) String conversationName,
                                String ownerName, String progressSummary, String nextStep,
                                OffsetDateTime updatedAt, int questionCount, int replyCount,
                                int taskCount, int completedTaskCount,
                                List<AwaitingQuestion> awaitingReply) {}

    public record ReplyToDto(long messageId, String senderName, String contentPreview) {}

    public record MessageDto(long id, String code, long conversationId, long senderId, String senderName,
                             String content, OffsetDateTime sentAt, ReplyToDto replyTo,
                             List<UserBrief> mentions) {}

    public record ReplyResultDto(MessageDto message, boolean deduplicated,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) QuestionRefDto question) {}

    public record ReplyRequest(@NotNull Long targetConversationId, Long questionId,
                               @NotBlank @Size(max = 2000) String content, Long replyToMessageId,
                               List<Long> citedMessageIds) {}

    public record PersonalTodoRequest(@NotBlank @Size(max = 80) String text, LocalDate dueDate) {}
}
