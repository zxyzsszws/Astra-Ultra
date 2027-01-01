package com.astra.core.chat.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.ConversationQuery;
import com.astra.core.chat.dto.ChatViews.ConversationDetail;
import com.astra.core.chat.dto.ChatViews.ConversationPage;
import com.astra.core.chat.dto.ChatViews.ConversationSummary;
import com.astra.core.chat.dto.ChatViews.MessageBrief;
import com.astra.core.chat.dto.ChatViews.MessageCandidate;
import com.astra.core.chat.dto.ChatViews.MessageCandidatePage;
import com.astra.core.chat.dto.ChatViews.MessageContext;
import com.astra.core.chat.dto.ChatViews.MessagePage;
import com.astra.core.chat.dto.ChatViews.MessageView;
import com.astra.core.chat.entity.ChatConversation;
import com.astra.core.chat.entity.ChatConversationMember;
import com.astra.core.chat.entity.ChatMessage;
import com.astra.core.chat.entity.ChatMessageMention;
import com.astra.core.chat.mapper.ChatConversationMapper;
import com.astra.core.chat.mapper.ChatConversationMemberMapper;
import com.astra.core.chat.mapper.ChatConversationMemberMapper.DirectPeer;
import com.astra.core.chat.mapper.ChatMessageMapper;
import com.astra.core.chat.mapper.ChatMessageMentionMapper;
import com.astra.core.identity.entity.IamUser;
import com.astra.core.identity.mapper.IamUserMapper;
import com.astra.core.identity.service.IdentityAccessService;
import com.astra.core.identity.service.UserViewAssembler;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 会话/消息 REST 查询服务（FR-MSG-01～09）：列表筛选搜索分页、详情、游标分页、
 * 来源消息上下文、获取或创建单聊。可见性全部按成员关系服务端裁剪。
 */
@Service
public class ChatQueryService {
  private static final int MENTION_SCAN_LIMIT = 30;
  private static final int MAX_PAGE_SIZE = 100;
  private static final int MAX_KEYWORD_LENGTH = 100;

  private final ChatConversationMapper conversations;
  private final ChatConversationMemberMapper members;
  private final ChatMessageMapper messages;
  private final ChatMessageMentionMapper mentions;
  private final IamUserMapper users;
  private final ChatMembershipService membership;
  private final IdentityAccessService access;
  private final UserViewAssembler userAssembler;
  private final MessageAssembler messageAssembler;
  private final ConversationQuery conversationQuery;
  private final AuditService audit;

  public ChatQueryService(ChatConversationMapper conversations,
                          ChatConversationMemberMapper members, ChatMessageMapper messages,
                          ChatMessageMentionMapper mentions, IamUserMapper users,
                          ChatMembershipService membership, IdentityAccessService access,
                          UserViewAssembler userAssembler, MessageAssembler messageAssembler,
                          ConversationQuery conversationQuery, AuditService audit) {
    this.conversations = conversations;
    this.members = members;
    this.messages = messages;
    this.mentions = mentions;
    this.users = users;
    this.membership = membership;
    this.access = access;
    this.userAssembler = userAssembler;
    this.messageAssembler = messageAssembler;
    this.conversationQuery = conversationQuery;
    this.audit = audit;
  }

  /** 我的会话列表：filter=all/group/dm/at；q 匹配名称/编号/最近一条消息摘要；按最后消息时间倒序。 */
  public ConversationPage listConversations(CurrentUser actor, String filter, String q,
                                            int page, int pageSize) {
    CurrentUser active = access.requireBusinessUser(actor);
    validatePaging(page, pageSize);
    String keyword = q == null ? "" : q.trim();
    if (keyword.length() > MAX_KEYWORD_LENGTH) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "搜索关键词过长");
    }
    Set<Long> ids = membership.conversationIdsOf(active.userId());
    if (ids.isEmpty()) {
      return new ConversationPage(List.of(), page, pageSize, 0);
    }
    String typeFilter = switch (filter == null ? "all" : filter) {
      case "group" -> "GROUP";
      case "dm" -> "DIRECT";
      case "at", "all" -> null;
      default -> throw new BusinessException(ErrorCode.BAD_REQUEST, "会话筛选参数无效");
    };
    List<ChatConversation> rows = new ArrayList<>();
    for (ChatConversation row : conversations.selectBatchIds(ids)) {
      if (typeFilter == null || typeFilter.equals(row.getConversationType())) {
        rows.add(row);
      }
    }
    Map<Long, String> peerNames = directPeerNames(rows, active.userId());
    List<SummaryEntry> entries = new ArrayList<>();
    for (ChatConversation row : rows) {
      SummaryEntry entry = summaryEntry(row, peerNames);
      if (keyword.isEmpty() || matches(entry, keyword)) {
        entries.add(entry);
      }
    }
    if ("at".equals(filter)) {
      entries = entries.stream().filter(entry -> hasRecentMention(entry.row.getId(), active.userId()))
          .toList();
    }
    entries = entries.stream().sorted(entryComparator()).toList();

    long total = entries.size();
    int fromIndex = Math.max(0, (page - 1) * pageSize);
    int toIndex = Math.min(entries.size(), fromIndex + pageSize);
    List<ConversationSummary> items = fromIndex >= toIndex ? List.of()
        : entries.subList(fromIndex, toIndex).stream()
            .map(entry -> toSummary(entry, "at".equals(filter)
                    || hasRecentMention(entry.row.getId(), active.userId()),
                canSend(active, entry.row.getId())))
            .toList();
    return new ConversationPage(items, page, pageSize, total);
  }

  public ConversationDetail getConversation(CurrentUser actor, long conversationId) {
    CurrentUser active = access.requireBusinessUser(actor);
    conversationQuery.requireReadable(active, conversationId);
    ChatConversation row = conversations.selectById(conversationId);
    List<com.astra.core.identity.dto.IdentityViews.UserSummary> memberViews =
        userAssembler.ordered(membership.memberUserIds(conversationId));
    long messageCount = messages.selectCount(
        new LambdaQueryWrapper<ChatMessage>().eq(ChatMessage::getConversationId, conversationId));
    return new ConversationDetail(row.getId(), row.getCode(), row.getConversationType(),
        row.getName() == null ? "" : row.getName(), memberViews, messageCount,
        canSend(active, conversationId));
  }

  /** 游标分页：无游标取最近一页；beforeId 向旧、afterId 向新；页内按 id 升序。 */
  public MessagePage listMessages(CurrentUser actor, long conversationId, Long beforeId,
                                  Long afterId, Integer limit) {
    access.requireBusinessUser(actor);
    conversationQuery.requireReadable(actor, conversationId);
    if (beforeId != null && afterId != null) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "beforeId 与 afterId 不能同时使用");
    }
    int size = normalizeLimit(limit);
    List<ChatMessage> ascending;
    boolean hasMore;
    Long nextAfterId = null;
    Long nextBeforeId = null;
    if (afterId != null) {
      List<ChatMessage> fetched = messages.selectList(
          conversationWrapper(conversationId).gt(ChatMessage::getId, afterId)
              .orderByAsc(ChatMessage::getId).last("LIMIT " + (size + 1)));
      hasMore = fetched.size() > size;
      ascending = hasMore ? fetched.subList(0, size) : fetched;
      nextAfterId = ascending.isEmpty() ? null : ascending.get(ascending.size() - 1).getId();
    } else if (beforeId != null) {
      List<ChatMessage> fetched = messages.selectList(
          conversationWrapper(conversationId).lt(ChatMessage::getId, beforeId)
              .orderByDesc(ChatMessage::getId).last("LIMIT " + (size + 1)));
      hasMore = fetched.size() > size;
      List<ChatMessage> page = hasMore ? fetched.subList(0, size) : fetched;
      ascending = new ArrayList<>(page);
      java.util.Collections.reverse(ascending);
      nextBeforeId = ascending.isEmpty() ? null : ascending.get(0).getId();
    } else {
      List<ChatMessage> fetched = messages.selectList(
          conversationWrapper(conversationId).orderByDesc(ChatMessage::getId)
              .last("LIMIT " + (size + 1)));
      hasMore = fetched.size() > size;
      List<ChatMessage> page = hasMore ? fetched.subList(0, size) : fetched;
      ascending = new ArrayList<>(page);
      java.util.Collections.reverse(ascending);
      nextBeforeId = ascending.isEmpty() ? null : ascending.get(0).getId();
    }
    List<MessageView> views = messageAssembler.toViews(ascending);
    return new MessagePage(views, hasMore, nextAfterId, nextBeforeId);
  }

  /** 发送结果的消息视图装配（发送后回读，含引用与提及明细）。 */
  public MessageView messageView(long messageId) {
    ChatMessage row = messages.selectById(messageId);
    if (row == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND, "消息不存在或不可见");
    }
    return messageAssembler.toView(row);
  }

  /** 来源消息上下文（FR-MSG-07）：锚点消息 + 前后各 N 条，均需当前用户可见；读取后再复核权限。 */
  public MessageContext getMessageContext(CurrentUser actor, long messageId, int before,
                                          int after) {
    if (before < 0 || before > 50 || after < 0 || after > 50) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "上下文条数必须在 0 到 50 之间");
    }
    CurrentUser active = access.requireBusinessUser(actor);
    ChatMessage anchor = messages.selectById(messageId);
    if (anchor == null || !membership.isMember(anchor.getConversationId(), active.userId())) {
      throw new BusinessException(ErrorCode.NOT_FOUND, "消息不存在或不可见");
    }
    ChatConversation conversation = conversations.selectById(anchor.getConversationId());

    List<ChatMessage> beforeRows = new ArrayList<>(messages.selectList(
        conversationWrapper(anchor.getConversationId()).lt(ChatMessage::getId, messageId)
            .orderByDesc(ChatMessage::getId).last("LIMIT " + before)));
    java.util.Collections.reverse(beforeRows);
    List<ChatMessage> afterRows = messages.selectList(
        conversationWrapper(anchor.getConversationId()).gt(ChatMessage::getId, messageId)
            .orderByAsc(ChatMessage::getId).last("LIMIT " + after));
    // 定位与再次发送的实时复核：成员被判权移除或角色变化后，不返回上下文内容。
    conversationQuery.requireReadable(active, anchor.getConversationId());
    ConversationSummary summary = toSummary(
        summaryEntry(conversation, directPeerNames(List.of(conversation), active.userId())),
        hasRecentMention(conversation.getId(), active.userId()),
        canSend(active, conversation.getId()));
    return new MessageContext(summary, messageAssembler.toView(anchor),
        messageAssembler.toViews(beforeRows), messageAssembler.toViews(afterRows));
  }

  /**
   * 消息候选（FR-MSG-12 / #53）：在可见会话范围内按消息编号或正文搜索，可限定会话；
   * 无关键词时按 (sent_at DESC, id DESC) 列出最近消息。权限过滤先于计数、摘要与分页。
   */
  public MessageCandidatePage searchMessages(CurrentUser actor, String q, Long conversationId,
                                             int page, int pageSize) {
    CurrentUser active = access.requireBusinessUser(actor);
    validatePaging(page, pageSize);
    String keyword = q == null ? "" : q.trim();
    if (keyword.length() > MAX_KEYWORD_LENGTH) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "搜索关键词过长");
    }
    List<Long> conversationIds;
    if (conversationId != null) {
      if (conversationId <= 0) {
        throw new BusinessException(ErrorCode.BAD_REQUEST, "会话参数无效");
      }
      conversationQuery.requireReadable(active, conversationId);
      conversationIds = List.of(conversationId);
    } else {
      conversationIds = new ArrayList<>(membership.conversationIdsOf(active.userId()));
    }
    if (conversationIds.isEmpty()) {
      return new MessageCandidatePage(List.of(), page, pageSize, 0);
    }

    long total = messages.selectCount(messageSearchWrapper(conversationIds, keyword));
    List<ChatMessage> rows = total == 0 ? List.of()
        : messages.selectList(messageSearchWrapper(conversationIds, keyword)
            .orderByDesc(ChatMessage::getSentAt).orderByDesc(ChatMessage::getId)
            .last("LIMIT " + ((long) (page - 1) * pageSize) + "," + pageSize));
    return new MessageCandidatePage(toCandidates(rows, active), page, pageSize, total);
  }

  private LambdaQueryWrapper<ChatMessage> messageSearchWrapper(List<Long> conversationIds,
                                                               String keyword) {
    LambdaQueryWrapper<ChatMessage> wrapper = new LambdaQueryWrapper<ChatMessage>()
        .in(ChatMessage::getConversationId, conversationIds);
    if (!keyword.isEmpty()) {
      wrapper.and(inner -> inner.like(ChatMessage::getCode, keyword)
          .or().like(ChatMessage::getContent, keyword));
    }
    return wrapper;
  }

  private List<MessageCandidate> toCandidates(List<ChatMessage> rows, CurrentUser active) {
    if (rows.isEmpty()) {
      return List.of();
    }
    List<Long> conversationIds = rows.stream().map(ChatMessage::getConversationId)
        .distinct().toList();
    List<ChatConversation> conversationRows = conversations.selectBatchIds(conversationIds);
    Map<Long, String> directNames = directPeerNames(conversationRows, active.userId());
    Map<Long, String> conversationNames = new HashMap<>();
    for (ChatConversation row : conversationRows) {
      String name = "DIRECT".equals(row.getConversationType())
          ? directNames.getOrDefault(row.getId(), "") : row.getName();
      conversationNames.put(row.getId(), name == null ? "" : name);
    }
    Set<Long> senderIds = rows.stream().map(ChatMessage::getSenderId)
        .collect(Collectors.toSet());
    Map<Long, String> senderNames = users.selectBatchIds(senderIds).stream()
        .collect(Collectors.toMap(IamUser::getId, IamUser::getName, (first, second) -> first));
    return rows.stream().map(row -> new MessageCandidate("MESSAGE", row.getId(), row.getCode(),
        MessageAssembler.preview(row.getContent()), row.getConversationId(),
        conversationNames.getOrDefault(row.getConversationId(), ""),
        senderNames.getOrDefault(row.getSenderId(), ""),
        ChatTimes.toOffset(row.getSentAt()))).toList();
  }

  /** 服务端实时写入判断：当前不可写（非成员）返回 false，其余身份鉴权错误继续向上抛出。 */
  private boolean canSend(CurrentUser active, long conversationId) {
    try {
      conversationQuery.requireWritable(active, conversationId);
      return true;
    } catch (BusinessException ex) {
      if (ex.code() == ErrorCode.NOT_FOUND) {
        return false;
      }
      throw ex;
    }
  }

  /** 获取或创建与指定用户的单聊（FR-DIR-05）；direct_key 保证双方唯一。 */
  @Transactional(rollbackFor = Exception.class)
  public ConversationDetail openDirectConversation(CurrentUser actor, long targetUserId) {
    CurrentUser active = access.requireBusinessUser(actor);
    if (targetUserId == active.userId()) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "不能与自己发起单聊");
    }
    IamUser target = users.selectById(targetUserId);
    if (target == null || "ADMIN".equals(target.getRole())) {
      throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
    }
    if (!"ACTIVE".equals(target.getStatus())) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "对方账号已停用，无法发起会话");
    }
    long min = Math.min(active.userId(), targetUserId);
    long max = Math.max(active.userId(), targetUserId);
    String directKey = min + ":" + max;
    ChatConversation existing = conversations.selectOne(
        new LambdaQueryWrapper<ChatConversation>().eq(ChatConversation::getDirectKey, directKey));
    if (existing != null) {
      return getConversation(actor, existing.getId());
    }
    ChatConversation row = new ChatConversation();
    row.setConversationType("DIRECT");
    row.setName("");
    row.setDirectKey(directKey);
    row.setCreatedBy(active.userId());
    // code 列非空且无默认值：先写唯一占位，插入拿到自增 id 后再更新为正式编号。
    row.setCode("C-" + System.nanoTime());
    conversations.insert(row);
    row.setCode("C" + String.format("%06d", row.getId()));
    conversations.updateById(row);
    addMember(row.getId(), active.userId());
    addMember(row.getId(), targetUserId);
    audit.append(active, new AuditService.Entry(AuditAction.DIRECT_CREATED,
        AuditTarget.CONVERSATION, row.getId(), row.getCode(), "创建单聊 " + row.getCode(),
        AuditService.Result.SUCCESS, org.slf4j.MDC.get("requestId")));
    return getConversation(actor, row.getId());
  }

  private void addMember(long conversationId, long userId) {
    ChatConversationMember member = new ChatConversationMember();
    member.setConversationId(conversationId);
    member.setUserId(userId);
    member.setJoinedAt(LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")));
    members.insert(member);
  }

  private LambdaQueryWrapper<ChatMessage> conversationWrapper(long conversationId) {
    return new LambdaQueryWrapper<ChatMessage>().eq(ChatMessage::getConversationId, conversationId);
  }

  private int normalizeLimit(Integer limit) {
    if (limit == null) {
      return 60;
    }
    if (limit < 1 || limit > 100) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "消息条数必须在 1 到 100 之间");
    }
    return limit;
  }

  private ChatMessage lastMessage(long conversationId) {
    return messages.selectOne(conversationWrapper(conversationId)
        .orderByDesc(ChatMessage::getId).last("LIMIT 1"));
  }

  private boolean hasRecentMention(long conversationId, long userId) {
    List<Long> recentIds = messages.selectList(conversationWrapper(conversationId)
            .select(ChatMessage::getId).orderByDesc(ChatMessage::getId)
            .last("LIMIT " + MENTION_SCAN_LIMIT))
        .stream().map(ChatMessage::getId).toList();
    if (recentIds.isEmpty()) {
      return false;
    }
    return mentions.selectCount(new LambdaQueryWrapper<ChatMessageMention>()
        .in(ChatMessageMention::getMessageId, recentIds)
        .eq(ChatMessageMention::getMentionedUserId, userId)) > 0;
  }

  private Map<Long, String> directPeerNames(List<ChatConversation> rows, long viewerId) {
    List<Long> directIds = rows.stream().filter(row -> "DIRECT".equals(row.getConversationType()))
        .map(ChatConversation::getId).toList();
    if (directIds.isEmpty()) {
      return Map.of();
    }
    return members.findDirectPeers(viewerId, directIds).stream()
        .filter(peer -> peer.name() != null && !peer.name().isBlank())
        .collect(Collectors.toMap(DirectPeer::conversationId, DirectPeer::name));
  }

  private SummaryEntry summaryEntry(ChatConversation row, Map<Long, String> peerNames) {
    String name = "DIRECT".equals(row.getConversationType())
        ? peerNames.getOrDefault(row.getId(), "") : row.getName();
    return new SummaryEntry(row, name == null ? "" : name, lastMessage(row.getId()));
  }

  private boolean matches(SummaryEntry entry, String keyword) {
    String normalized = keyword.toLowerCase();
    if (entry.name.toLowerCase().contains(normalized)) {
      return true;
    }
    ChatConversation row = entry.row;
    ChatMessage last = entry.last;
    if (row.getCode() != null && row.getCode().toLowerCase().contains(normalized)) {
      return true;
    }
    return last != null && last.getContent() != null
        && last.getContent().toLowerCase().contains(normalized);
  }

  private Comparator<SummaryEntry> entryComparator() {
    return Comparator.<SummaryEntry, LocalDateTime>comparing(
            entry -> entry.row.getLastMessageAt() == null
                ? entry.row.getCreatedAt() : entry.row.getLastMessageAt(),
            Comparator.nullsLast(Comparator.reverseOrder()))
        .thenComparing(entry -> entry.row.getId());
  }

  private ConversationSummary toSummary(SummaryEntry entry, boolean mention, boolean canSend) {
    ChatConversation row = entry.row;
    MessageBrief last = entry.last == null ? null : messageAssembler.toBrief(entry.last);
    return new ConversationSummary(row.getId(), row.getCode(), row.getConversationType(),
        entry.name, (int) membership.memberCount(row.getId()),
        last, mention, canSend);
  }

  private void validatePaging(int page, int pageSize) {
    if (page < 1) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "页码必须大于等于 1");
    }
    if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
      throw new BusinessException(ErrorCode.BAD_REQUEST, "每页条数必须在 1 到 100 之间");
    }
  }

  private record SummaryEntry(ChatConversation row, String name, ChatMessage last) {}
}
