package com.astra.core.chat.dto;

import com.astra.core.identity.dto.IdentityViews.UserSummary;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

/** chat 域对外视图（会话/消息/SSE 帧）。字段与 docs/openapi.yaml 对应 schema 对齐。 */
public final class ChatViews {
  private ChatViews() {}

  public record MessageBrief(long id, String code, long senderId, String senderName,
                             String contentPreview, OffsetDateTime sentAt) {}

  /** name 为群名或当前用户可见的单聊对方姓名，无法确定时为空字符串。 */
  public record ConversationSummary(long id, String code, String type, String name, int memberCount,
                                    MessageBrief lastMessage, boolean hasMention, boolean canSend) {}

  public record ConversationDetail(long id, String code, String type, String name,
                                   List<UserSummary> members, long visibleMessageCount,
                                   boolean canSend) {}

  public record ConversationPage(List<ConversationSummary> items, int page, int pageSize, long total) {}

  public record UserBrief(long id, String name) {}

  public record ReplyRef(long messageId, String senderName, String contentPreview) {}

  public record MessageView(long id, String code, long conversationId, long senderId, String senderName,
                            String senderPosition, String content, OffsetDateTime sentAt, ReplyRef replyTo,
                            List<UserBrief> mentions) {}

  public record MessagePage(List<MessageView> items, boolean hasMore, Long nextAfterId,
                            Long nextBeforeId) {}

  /** 消息候选（OpenAPI CandidateResponse.data.items，type 固定 MESSAGE）：label 为正文摘录。 */
  public record MessageCandidate(String type, long id, String code, String label,
                                 long conversationId, String conversationName, String senderName,
                                 OffsetDateTime sentAt) {}

  public record MessageCandidatePage(List<MessageCandidate> items, int page, int pageSize,
                                     long total) {}

  public record MessageContext(ConversationSummary conversation, MessageView anchor,
                               List<MessageView> before, List<MessageView> after) {}

  public record SendMessageRequest(@NotBlank @Size(max = 2000) String content,
                                   Long replyToMessageId, Set<Long> mentionedUserIds) {}

  public record SendMessageResult(boolean deduplicated, MessageView message) {}

  public record DirectConversationRequest(@NotNull Long userId) {}
}
