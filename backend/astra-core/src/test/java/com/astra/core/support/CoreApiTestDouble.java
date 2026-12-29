package com.astra.core.support;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.api.MessageCommand;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.UserDirectoryQuery;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Test-only in-memory implementation of the six public astra-core API interfaces.
 *
 * <p>It models active membership visibility, directory rules, explicit client-key replay, the
 * 60-second BR-13 content window, and a 24-hour client-key lifetime. It does not model database
 * transactions, rollback, Redis, persistence, or message-created publication. Passing tests
 * against this double is not evidence of a working production core.</p>
 */
public final class CoreApiTestDouble
    implements CurrentUserProvider, UserDirectoryQuery, ConversationQuery, MessageQuery,
        MessageCommand, AuditService {

  private static final Duration CONTENT_DEDUPE_WINDOW = Duration.ofSeconds(60);
  private static final Duration CLIENT_KEY_RETENTION = Duration.ofHours(24);
  private static final int MAX_MESSAGE_LENGTH = 2000;
  private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;

  private final Map<Long, Account> accounts = new LinkedHashMap<>();
  private final Map<Long, Conversation> conversations = new LinkedHashMap<>();
  private final Map<Long, Set<Long>> members = new LinkedHashMap<>();
  private final Map<Long, StoredSend> sendsByMessage = new LinkedHashMap<>();
  private final Map<String, StoredSend> sendsByClientKey = new LinkedHashMap<>();
  private final List<Entry> auditEntries = new ArrayList<>();
  private final AtomicLong nextMessageId = new AtomicLong(900_000L);
  private OffsetDateTime now = OffsetDateTime.parse("2026-12-28T10:00:00+08:00");
  private CurrentUser currentUser;

  private record Account(CurrentUser user, String departmentName) {}

  private record SendFingerprint(long senderId, long conversationId, String content,
                                 Long replyToMessageId, Set<Long> mentionedUserIds,
                                 String intent) {
    private static SendFingerprint of(CurrentUser actor, Send command) {
      return new SendFingerprint(actor.userId(), command.conversationId(), command.content(),
          command.replyToMessageId(), Set.copyOf(command.mentionedUserIds()), command.intent());
    }
  }

  private record StoredSend(Message message, SendFingerprint fingerprint) {}

  public CoreApiTestDouble addUser(CurrentUser user, String departmentName) {
    Objects.requireNonNull(user, "user");
    accounts.put(user.userId(),
        new Account(user, departmentName == null ? "" : departmentName));
    return this;
  }

  public CoreApiTestDouble addConversation(long id, String code, String name, Long... memberIds) {
    conversations.put(id, new Conversation(id, code, name == null ? "" : name));
    Set<Long> conversationMembers = new LinkedHashSet<>();
    if (memberIds != null) {
      for (Long memberId : memberIds) {
        if (memberId != null) {
          conversationMembers.add(memberId);
        }
      }
    }
    members.put(id, conversationMembers);
    return this;
  }

  public CoreApiTestDouble addMessage(long id, long conversationId, long senderId, String content,
                                      OffsetDateTime sentAt, Long replyToMessageId,
                                      Set<Long> mentionedUserIds) {
    Account sender = accountOrThrow(senderId);
    Set<Long> mentions = mentionedUserIds == null ? Set.of() : Set.copyOf(mentionedUserIds);
    Message message = new Message(id, String.format("MA%06d", id), conversationId, senderId,
        sender.user().name(), content, sentAt, replyToMessageId, mentions);
    SendFingerprint fingerprint = new SendFingerprint(senderId, conversationId, content,
        replyToMessageId, mentions, "chat");
    sendsByMessage.put(id, new StoredSend(message, fingerprint));
    return this;
  }

  public CoreApiTestDouble setCurrentUser(CurrentUser user) {
    currentUser = user;
    return this;
  }

  public CoreApiTestDouble setNow(OffsetDateTime now) {
    this.now = Objects.requireNonNull(now, "now");
    return this;
  }

  public CoreApiTestDouble advanceSeconds(long seconds) {
    now = now.plusSeconds(seconds);
    return this;
  }

  public List<Entry> audits() {
    return List.copyOf(auditEntries);
  }

  public List<Message> messages() {
    return sendsByMessage.values().stream()
        .map(StoredSend::message)
        .toList();
  }

  @Override
  public CurrentUser requireCurrent() {
    if (currentUser == null) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "当前用户未登录");
    }
    return requireActive(currentUser.userId());
  }

  @Override
  public CurrentUser requireActive(long userId) {
    Account account = accounts.get(userId);
    if (account == null) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "当前账号不可用");
    }
    if (account.user().status() != CurrentUser.AccountStatus.ACTIVE) {
      throw new BusinessException(ErrorCode.AUTH_ACCOUNT_DISABLED, "账号已停用，请联系系统管理员");
    }
    return account.user();
  }

  @Override
  public Map<Long, User> findUsers(CurrentUser actor, Set<Long> userIds) {
    CurrentUser active = requireActiveUser(actor);
    if (active.role() == CurrentUser.Role.ADMIN) {
      return Map.of();
    }
    Map<Long, User> result = new LinkedHashMap<>();
    if (userIds == null) {
      return result;
    }
    for (Long userId : userIds) {
      Account account = accounts.get(userId);
      if (account != null && account.user().role() != CurrentUser.Role.ADMIN) {
        result.put(userId, directoryUser(account));
      }
    }
    return result;
  }

  @Override
  public User requireActiveBusinessUser(CurrentUser actor, long userId) {
    requireBusinessUser(actor);
    Account account = accounts.get(userId);
    if (account == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
    }
    if (account.user().status() != CurrentUser.AccountStatus.ACTIVE
        || account.user().role() == CurrentUser.Role.ADMIN) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "目标账号不是可指派的活跃业务用户");
    }
    return directoryUser(account);
  }

  @Override
  public Set<Long> visibleConversationIds(CurrentUser actor) {
    CurrentUser active = requireActiveUser(actor);
    if (active.role() == CurrentUser.Role.ADMIN) {
      return Set.of();
    }
    Set<Long> result = new LinkedHashSet<>();
    for (Long conversationId : conversations.keySet()) {
      if (isMember(conversationId, active.userId())) {
        result.add(conversationId);
      }
    }
    return Set.copyOf(result);
  }

  @Override
  public Conversation requireReadable(CurrentUser actor, long conversationId) {
    CurrentUser active = requireBusinessUser(actor);
    return requireMemberConversation(active, conversationId);
  }

  @Override
  public Conversation requireWritable(CurrentUser actor, long conversationId) {
    CurrentUser active = requireBusinessUser(actor);
    return requireMemberConversation(active, conversationId);
  }

  @Override
  public Map<Long, Message> findVisible(CurrentUser actor, Set<Long> messageIds) {
    CurrentUser active = requireActiveUser(actor);
    Map<Long, Message> result = new LinkedHashMap<>();
    if (active.role() == CurrentUser.Role.ADMIN || messageIds == null) {
      return result;
    }
    for (Long messageId : messageIds) {
      StoredSend stored = sendsByMessage.get(messageId);
      if (stored != null && isMember(stored.message().conversationId(), active.userId())) {
        result.put(messageId, stored.message());
      }
    }
    return result;
  }

  @Override
  public List<Message> visibleMessages(CurrentUser actor, long conversationId,
                                       Set<Long> messageIds, OffsetDateTime from,
                                       OffsetDateTime to, int limit) {
    CurrentUser active = requireBusinessUser(actor);
    requireMemberConversation(active, conversationId);
    if (limit < 1 || limit > 100) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "消息条数必须在 1 到 100 之间");
    }
    if (from != null && to != null && from.isAfter(to)) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "时间范围无效");
    }

    Set<Long> requestedIds = messageIds == null ? Set.of() : messageIds;
    List<Message> matching = new ArrayList<>();
    for (StoredSend stored : sendsByMessage.values()) {
      Message message = stored.message();
      if (message.conversationId() != conversationId) {
        continue;
      }
      if (!requestedIds.isEmpty() && !requestedIds.contains(message.id())) {
        continue;
      }
      if (from != null && message.sentAt().isBefore(from)) {
        continue;
      }
      if (to != null && !message.sentAt().isBefore(to)) {
        continue;
      }
      matching.add(message);
    }
    matching.sort(Comparator.comparingLong(Message::id));
    int start = Math.max(0, matching.size() - limit);
    return List.copyOf(matching.subList(start, matching.size()));
  }

  @Override
  public synchronized MessageCommand.Result send(CurrentUser actor, Send command) {
    CurrentUser active = requireBusinessUser(actor);
    requireMemberConversation(active, command.conversationId());
    validateSend(active, command);

    SendFingerprint fingerprint = SendFingerprint.of(active, command);
    String clientKey = clientKey(active, command);
    StoredSend keyed = clientKey == null ? null : sendsByClientKey.get(clientKey);
    if (keyed != null) {
      if (keyed.message().sentAt().isBefore(now.minus(CLIENT_KEY_RETENTION))) {
        sendsByClientKey.remove(clientKey);
      } else {
        if (!keyed.fingerprint().equals(fingerprint)) {
          throw new BusinessException(ErrorCode.CONFLICT, "同一幂等键的请求参数不一致");
        }
        return new MessageCommand.Result(keyed.message(), true);
      }
    }

    StoredSend windowMatch = findContentWindowMatch(active, command);
    if (windowMatch != null) {
      if (!windowMatch.fingerprint().equals(fingerprint)) {
        throw new BusinessException(ErrorCode.CONFLICT, "相同消息内容与既有请求的指纹不一致");
      }
      return new MessageCommand.Result(windowMatch.message(), true);
    }

    long id = nextMessageId.incrementAndGet();
    String code = String.format("MA%06d", id);
    Message message = new Message(id, code, command.conversationId(), active.userId(),
        active.name(), command.content(), now, command.replyToMessageId(),
        Set.copyOf(command.mentionedUserIds()));
    StoredSend stored = new StoredSend(message, fingerprint);
    sendsByMessage.put(id, stored);
    if (clientKey != null) {
      sendsByClientKey.put(clientKey, stored);
    }
    append(active, new Entry(AuditAction.MESSAGE_SENT, AuditTarget.MESSAGE, id, code,
        "发送消息 " + code, AuditService.Result.SUCCESS, "test"));
    return new MessageCommand.Result(message, false);
  }

  @Override
  public void append(CurrentUser actor, Entry entry) {
    if (entry == null) {
      throw new IllegalArgumentException("entry must not be null");
    }
    auditEntries.add(entry);
  }

  private void validateSend(CurrentUser active, Send command) {
    if (command.content() == null || command.content().isBlank()) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "消息正文不能为空");
    }
    if (command.content().length() > MAX_MESSAGE_LENGTH) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "消息正文超出长度限制");
    }
    if (command.intent() == null || command.intent().isBlank()) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "发送意图不能为空");
    }
    if (command.idempotencyKey() != null
        && command.idempotencyKey().length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "幂等键超出长度限制");
    }
    if (command.replyToMessageId() != null) {
      StoredSend target = sendsByMessage.get(command.replyToMessageId());
      if (target == null || target.message().conversationId() != command.conversationId()) {
        throw new BusinessException(ErrorCode.BAD_REQUEST, "引用消息不在目标会话中");
      }
    }
    for (Long mentionedUserId : command.mentionedUserIds()) {
      if (!isMember(command.conversationId(), mentionedUserId)
          || !isActiveBusinessUser(mentionedUserId)) {
        throw new BusinessException(ErrorCode.BAD_REQUEST, "提及成员不可用");
      }
    }
  }

  private StoredSend findContentWindowMatch(CurrentUser active, Send command) {
    OffsetDateTime lowerBound = now.minus(CONTENT_DEDUPE_WINDOW);
    for (StoredSend stored : sendsByMessage.values()) {
      Message message = stored.message();
      if (message.senderId() != active.userId()
          || message.conversationId() != command.conversationId()) {
        continue;
      }
      if (!Objects.equals(message.content(), command.content())
          || !Objects.equals(message.replyToMessageId(), command.replyToMessageId())) {
        continue;
      }
      if (message.sentAt().isBefore(lowerBound) || message.sentAt().isAfter(now)) {
        continue;
      }
      return stored;
    }
    return null;
  }

  private String clientKey(CurrentUser active, Send command) {
    if (command.idempotencyKey() == null || command.idempotencyKey().isBlank()) {
      return null;
    }
    return active.userId() + ":" + command.conversationId() + ":" + command.idempotencyKey();
  }

  private CurrentUser requireActiveUser(CurrentUser actor) {
    if (actor == null) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "当前用户未登录");
    }
    return requireActive(actor.userId());
  }

  private CurrentUser requireBusinessUser(CurrentUser actor) {
    CurrentUser active = requireActiveUser(actor);
    if (active.role() == CurrentUser.Role.ADMIN) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "系统管理员不能访问业务会话");
    }
    return active;
  }

  private Conversation requireMemberConversation(CurrentUser active, long conversationId) {
    Conversation conversation = conversations.get(conversationId);
    if (conversation == null || !isMember(conversationId, active.userId())) {
      throw new BusinessException(ErrorCode.NOT_FOUND, "会话不存在或不可访问");
    }
    return conversation;
  }

  private boolean isMember(long conversationId, long userId) {
    return members.getOrDefault(conversationId, Set.of()).contains(userId);
  }

  private boolean isActiveBusinessUser(long userId) {
    Account account = accounts.get(userId);
    return account != null
        && account.user().status() == CurrentUser.AccountStatus.ACTIVE
        && account.user().role() != CurrentUser.Role.ADMIN;
  }

  private Account accountOrThrow(long userId) {
    Account account = accounts.get(userId);
    if (account == null) {
      throw new IllegalStateException("Missing fixture account: " + userId);
    }
    return account;
  }

  private User directoryUser(Account account) {
    CurrentUser user = account.user();
    return new User(user.userId(), user.name(), user.departmentId(), account.departmentName(),
        user.role(), user.status());
  }
}
