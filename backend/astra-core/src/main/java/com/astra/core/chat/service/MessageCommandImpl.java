package com.astra.core.chat.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.MessageCommand;
import com.astra.core.api.MessageQuery;
import com.astra.core.chat.entity.ChatConversation;
import com.astra.core.chat.entity.ChatMessage;
import com.astra.core.chat.entity.ChatMessageDedupe;
import com.astra.core.chat.entity.ChatMessageMention;
import com.astra.core.chat.mapper.ChatConversationMapper;
import com.astra.core.chat.mapper.ChatMessageDedupeMapper;
import com.astra.core.chat.mapper.ChatMessageMapper;
import com.astra.core.chat.mapper.ChatMessageMentionMapper;
import com.astra.core.config.MessageProperties;
import com.astra.core.identity.entity.IamUser;
import com.astra.core.identity.mapper.IamUserMapper;
import com.astra.core.identity.service.IdentityAccessService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * MessageCommand 生产实现（BR-13 幂等，技术方案 §3.4）：
 * 会话行锁串行发送 → 校验 → 客户端键/60 秒内容窗口查重（完整指纹相符才复用，缺失或不符 409）
 * → 新消息/提及/去重记录/会话时间/审计同一事务 → 提交后才推送 SSE。
 */
@Service
public class MessageCommandImpl implements MessageCommand {
  private static final int MAX_CONTENT_LENGTH = 2000;
  private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;
  private static final Duration CLIENT_KEY_RETENTION = Duration.ofHours(24);

  private final ChatConversationMapper conversations;
  private final ChatMessageMapper messages;
  private final ChatMessageMentionMapper mentions;
  private final ChatMessageDedupeMapper dedupes;
  private final ChatMembershipService membership;
  private final IamUserMapper users;
  private final IdentityAccessService access;
  private final AuditService audit;
  private final ChatEventBus eventBus;
  private final MessageProperties properties;
  private final ObjectMapper json;

  public MessageCommandImpl(ChatConversationMapper conversations, ChatMessageMapper messages,
                            ChatMessageMentionMapper mentions, ChatMessageDedupeMapper dedupes,
                            ChatMembershipService membership, IamUserMapper users,
                            IdentityAccessService access, AuditService audit, ChatEventBus eventBus,
                            MessageProperties properties, ObjectMapper json) {
    this.conversations = conversations;
    this.messages = messages;
    this.mentions = mentions;
    this.dedupes = dedupes;
    this.membership = membership;
    this.users = users;
    this.access = access;
    this.audit = audit;
    this.eventBus = eventBus;
    this.properties = properties;
    this.json = json;
  }

  public record MessageCreatedPayload(long conversationId, long messageId, long senderId,
                                       OffsetDateTime sentAt) {}

  public record ConversationUpdatedPayload(long conversationId, OffsetDateTime lastMessageAt) {}

  @Override
  @Transactional(rollbackFor = Exception.class)
  public Result send(CurrentUser actor, Send command) {
    CurrentUser active = access.requireActiveUser(actor);
    if (active.role() == CurrentUser.Role.ADMIN) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "系统管理员不能发送业务消息");
    }
    validate(command);
    long conversationId = command.conversationId();

    ChatConversation conversation = conversations.lockById(conversationId);
    if (conversation == null || !membership.isMember(conversationId, active.userId())) {
      throw new BusinessException(ErrorCode.NOT_FOUND, "会话不存在或不可访问");
    }
    if (command.replyToMessageId() != null) {
      ChatMessage target = messages.selectById(command.replyToMessageId());
      if (target == null || target.getConversationId() != conversationId) {
        throw new BusinessException(ErrorCode.BAD_REQUEST, "引用消息不在目标会话中");
      }
    }
    validateMentions(conversationId, command.mentionedUserIds());

    String contentHash = Sha256.hex(command.content());
    String clientKeyHash = command.idempotencyKey() == null || command.idempotencyKey().isBlank()
        ? null : Sha256.hex(command.idempotencyKey());
    long replyKey = command.replyToMessageId() == null ? 0L : command.replyToMessageId();
    String intentHash = intentHash(command, replyKey);

    if (clientKeyHash != null) {
      ChatMessageDedupe row = dedupes.findByClientKey(active.userId(), conversationId, clientKeyHash);
      if (row != null) {
        if (expired(row)) {
          dedupes.deleteById(row.getId());
        } else {
          requireFingerprint(row, intentHash, "同一幂等键的请求参数不一致");
          Result replay = replay(row, active);
          if (replay != null) {
            return replay;
          }
        }
      }
    }

    long bucket = System.currentTimeMillis() / 1000L / properties.dedupeBucketSeconds();
    LocalDateTime now = ChatTimes.now();
    LocalDateTime windowStart = now.minusSeconds(properties.dedupeBucketSeconds());
    List<ChatMessageDedupe> windowRows = dedupes.findInWindow(active.userId(), conversationId,
        replyKey, contentHash, bucket, bucket - 1);
    for (ChatMessageDedupe row : windowRows) {
      if (row.getCreatedAt() == null || row.getCreatedAt().isBefore(windowStart)) {
        continue;
      }
      requireFingerprint(row, intentHash, "相同消息内容与既有请求的指纹不一致");
      Result replay = replay(row, active);
      if (replay != null) {
        return replay;
      }
    }

    ChatMessage row = new ChatMessage();
    row.setConversationId(conversationId);
    row.setSenderId(active.userId());
    row.setContent(command.content());
    row.setSentAt(now);
    row.setReplyToMessageId(command.replyToMessageId());
    // code 列非空且无默认值：先写唯一占位，插入拿到自增 id 后再更新为正式编号。
    row.setCode("MA-" + System.nanoTime());
    messages.insert(row);
    row.setCode("MA" + String.format("%06d", row.getId()));
    messages.updateById(row);

    Set<Long> sortedMentions = new TreeSet<>(command.mentionedUserIds());
    for (Long mentionedUserId : sortedMentions) {
      ChatMessageMention mention = new ChatMessageMention();
      mention.setMessageId(row.getId());
      mention.setMentionedUserId(mentionedUserId);
      mentions.insert(mention);
    }

    ChatMessageDedupe dedupe = new ChatMessageDedupe();
    dedupe.setSenderId(active.userId());
    dedupe.setConversationId(conversationId);
    dedupe.setReplyToMessageId(replyKey);
    dedupe.setContentHash(contentHash);
    dedupe.setDedupeBucket(bucket);
    dedupe.setMessageId(row.getId());
    dedupe.setIntentHash(intentHash);
    dedupe.setClientKeyHash(clientKeyHash);
    dedupe.setCreatedAt(now);
    dedupes.insert(dedupe);

    conversation.setLastMessageAt(now);
    conversations.updateById(conversation);

    audit.append(active, new AuditService.Entry(AuditAction.MESSAGE_SENT, AuditTarget.MESSAGE,
        row.getId(), row.getCode(), "发送消息 " + row.getCode(), AuditService.Result.SUCCESS,
        MDC.get("requestId")));

    List<Long> memberIds = membership.memberUserIds(conversationId);
    publishAfterCommit(memberIds, conversationId, row.getId(), active.userId(), now);

    MessageQuery.Message message = new MessageQuery.Message(row.getId(), row.getCode(),
        conversationId, active.userId(), active.name(), row.getContent(),
        ChatTimes.toOffset(row.getSentAt()), row.getReplyToMessageId(),
        Set.copyOf(sortedMentions));
    return new Result(message, false);
  }

  private void validate(Send command) {
    if (command.content() == null || command.content().isBlank()) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "消息正文不能为空");
    }
    if (command.content().length() > MAX_CONTENT_LENGTH) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "消息正文超出长度限制");
    }
    if (command.intent() == null || command.intent().isBlank()) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "发送意图不能为空");
    }
    if (command.idempotencyKey() != null
        && command.idempotencyKey().length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "幂等键超出长度限制");
    }
  }

  private void validateMentions(long conversationId, Set<Long> mentionedUserIds) {
    if (mentionedUserIds == null || mentionedUserIds.isEmpty()) {
      return;
    }
    Set<Long> candidates = new LinkedHashSet<>(mentionedUserIds);
    for (Long mentionedUserId : candidates) {
      if (!membership.isMember(conversationId, mentionedUserId)) {
        throw new BusinessException(ErrorCode.BAD_REQUEST, "提及成员不可用");
      }
    }
    List<IamUser> mentioned = new ArrayList<>(users.selectBatchIds(candidates));
    if (mentioned.size() != candidates.size()) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "提及成员不可用");
    }
    for (IamUser user : mentioned) {
      if (!"ACTIVE".equals(user.getStatus()) || "ADMIN".equals(user.getRole())) {
        throw new BusinessException(ErrorCode.BAD_REQUEST, "提及成员不可用");
      }
    }
  }

  private boolean expired(ChatMessageDedupe row) {
    return row.getCreatedAt() == null
        || row.getCreatedAt().isBefore(ChatTimes.now().minus(CLIENT_KEY_RETENTION));
  }

  private void requireFingerprint(ChatMessageDedupe row, String intentHash, String message) {
    if (row.getIntentHash() == null || !row.getIntentHash().equals(intentHash)) {
      throw new BusinessException(ErrorCode.CONFLICT, message);
    }
  }

  private Result replay(ChatMessageDedupe row, CurrentUser active) {
    ChatMessage original = messages.selectById(row.getMessageId());
    if (original == null) {
      return null;
    }
    Set<Long> mentionIds = mentions.selectList(
            new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<ChatMessageMention>()
                .eq(ChatMessageMention::getMessageId, original.getId()))
        .stream().map(ChatMessageMention::getMentionedUserId).collect(java.util.stream.Collectors.toSet());
    MessageQuery.Message message = new MessageQuery.Message(original.getId(), original.getCode(),
        original.getConversationId(), original.getSenderId(), active.name(),
        original.getContent(), ChatTimes.toOffset(original.getSentAt()),
        original.getReplyToMessageId(), mentionIds);
    return new Result(message, true);
  }

  private String intentHash(Send command, long replyKey) {
    List<Object> parts = List.of(command.conversationId(), replyKey, command.content(),
        new TreeSet<>(command.mentionedUserIds() == null ? Set.of() : command.mentionedUserIds()),
        command.intent());
    try {
      return Sha256.hex(json.writeValueAsString(parts));
    } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
      throw new IllegalStateException("幂等指纹序列化失败", ex);
    }
  }

  private void publishAfterCommit(List<Long> memberIds, long conversationId, long messageId,
                                  long senderId, LocalDateTime sentAt) {
    OffsetDateTime at = ChatTimes.toOffset(sentAt);
    MessageCreatedPayload created = new MessageCreatedPayload(conversationId, messageId, senderId, at);
    ConversationUpdatedPayload updated = new ConversationUpdatedPayload(conversationId, at);
    Runnable publish = () -> {
      for (Long memberId : memberIds) {
        eventBus.publish(memberId, new ChatEventBus.ChatSseEvent("message.created", created));
        eventBus.publish(memberId, new ChatEventBus.ChatSseEvent("conversation.updated", updated));
      }
    };
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          publish.run();
        }
      });
    } else {
      publish.run();
    }
  }
}
