package com.astra.core.chat.service;

import com.astra.core.api.MessageQuery;
import com.astra.core.chat.dto.ChatViews.MessageBrief;
import com.astra.core.chat.dto.ChatViews.MessageView;
import com.astra.core.chat.dto.ChatViews.ReplyRef;
import com.astra.core.chat.dto.ChatViews.UserBrief;
import com.astra.core.chat.entity.ChatMessage;
import com.astra.core.chat.entity.ChatMessageMention;
import com.astra.core.chat.mapper.ChatMessageMapper;
import com.astra.core.chat.mapper.ChatMessageMentionMapper;
import com.astra.core.identity.entity.IamUser;
import com.astra.core.identity.mapper.IamUserMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** ChatMessage → API 视图装配（发送人、引用、@ 批量一次查出）。 */
@Component
public class MessageAssembler {
  private static final int PREVIEW_LENGTH = 60;

  private final ChatMessageMapper messages;
  private final ChatMessageMentionMapper mentions;
  private final IamUserMapper users;

  public MessageAssembler(ChatMessageMapper messages, ChatMessageMentionMapper mentions,
                          IamUserMapper users) {
    this.messages = messages;
    this.mentions = mentions;
    this.users = users;
  }

  public List<MessageQuery.Message> toApiMessages(List<ChatMessage> rows) {
    if (rows.isEmpty()) {
      return List.of();
    }
    Map<Long, IamUser> senders = senders(rows.stream().map(ChatMessage::getSenderId).toList());
    Map<Long, Set<Long>> mentionMap = mentionMap(rows.stream().map(ChatMessage::getId).toList());
    return rows.stream().map(row -> {
      IamUser sender = senders.get(row.getSenderId());
      return new MessageQuery.Message(row.getId(), row.getCode(), row.getConversationId(),
          row.getSenderId(), sender == null ? "" : sender.getName(), row.getContent(),
          ChatTimes.toOffset(row.getSentAt()), row.getReplyToMessageId(),
          mentionMap.getOrDefault(row.getId(), Set.of()));
    }).toList();
  }

  public List<MessageView> toViews(List<ChatMessage> rows) {
    if (rows.isEmpty()) {
      return List.of();
    }
    Map<Long, IamUser> senders = senders(rows.stream().map(ChatMessage::getSenderId).toList());
    Map<Long, Set<Long>> mentionMap = mentionMap(rows.stream().map(ChatMessage::getId).toList());
    Set<Long> replyIds = rows.stream().map(ChatMessage::getReplyToMessageId)
        .filter(id -> id != null).collect(Collectors.toCollection(LinkedHashSet::new));
    Map<Long, ChatMessage> replyTargets = replyTargets(replyIds);
    Map<Long, IamUser> replySenders = replyTargets.isEmpty() ? Map.of()
        : senders(replyTargets.values().stream().map(ChatMessage::getSenderId).toList());
    return rows.stream().map(row -> toView(row, senders.get(row.getSenderId()), mentionMap,
        replyTargets, replySenders)).toList();
  }

  public MessageView toView(ChatMessage row) {
    return toViews(List.of(row)).get(0);
  }

  public MessageBrief toBrief(ChatMessage row) {
    IamUser sender = users.selectById(row.getSenderId());
    return new MessageBrief(row.getId(), row.getCode(), row.getSenderId(),
        sender == null ? "" : sender.getName(), preview(row.getContent()),
        ChatTimes.toOffset(row.getSentAt()));
  }

  private MessageView toView(ChatMessage row, IamUser sender, Map<Long, Set<Long>> mentionMap,
                             Map<Long, ChatMessage> replyTargets, Map<Long, IamUser> replySenders) {
    ReplyRef replyTo = null;
    if (row.getReplyToMessageId() != null) {
      ChatMessage target = replyTargets.get(row.getReplyToMessageId());
      if (target != null) {
        IamUser targetSender = replySenders.get(target.getSenderId());
        replyTo = new ReplyRef(target.getId(), targetSender == null ? "" : targetSender.getName(),
            preview(target.getContent()));
      } else {
        replyTo = new ReplyRef(row.getReplyToMessageId(), "", "");
      }
    }
    Set<Long> mentionedIds = mentionMap.getOrDefault(row.getId(), Set.of());
    List<UserBrief> mentionViews = mentionedIds.isEmpty() ? List.of()
        : users.selectBatchIds(mentionedIds).stream()
            .sorted((a, b) -> Long.compare(a.getId(), b.getId()))
            .map(user -> new UserBrief(user.getId(), user.getName())).toList();
    return new MessageView(row.getId(), row.getCode(), row.getConversationId(), row.getSenderId(),
        sender == null ? "" : sender.getName(), sender == null ? "" : sender.getPosition(),
        row.getContent(), ChatTimes.toOffset(row.getSentAt()), replyTo, mentionViews);
  }

  private Map<Long, IamUser> senders(List<Long> senderIds) {
    Set<Long> distinct = senderIds.stream().collect(Collectors.toCollection(LinkedHashSet::new));
    if (distinct.isEmpty()) {
      return Map.of();
    }
    return users.selectBatchIds(distinct).stream()
        .collect(Collectors.toMap(IamUser::getId, user -> user, (a, b) -> a, LinkedHashMap::new));
  }

  private Map<Long, Set<Long>> mentionMap(List<Long> messageIds) {
    Set<Long> distinct = messageIds.stream().collect(Collectors.toCollection(LinkedHashSet::new));
    if (distinct.isEmpty()) {
      return Map.of();
    }
    Map<Long, Set<Long>> result = new LinkedHashMap<>();
    List<ChatMessageMention> rows = new ArrayList<>();
    if (distinct.size() > 1000) {
      List<Long> ordered = new ArrayList<>(distinct);
      for (int from = 0; from < ordered.size(); from += 1000) {
        rows.addAll(mentions.selectList(new LambdaQueryWrapper<ChatMessageMention>()
            .in(ChatMessageMention::getMessageId,
                ordered.subList(from, Math.min(ordered.size(), from + 1000)))));
      }
    } else {
      rows = mentions.selectList(new LambdaQueryWrapper<ChatMessageMention>()
          .in(ChatMessageMention::getMessageId, distinct));
    }
    for (ChatMessageMention row : rows) {
      result.computeIfAbsent(row.getMessageId(), id -> new LinkedHashSet<>())
          .add(row.getMentionedUserId());
    }
    return result;
  }

  private Map<Long, ChatMessage> replyTargets(Set<Long> replyIds) {
    if (replyIds.isEmpty()) {
      return Map.of();
    }
    return messages.selectBatchIds(replyIds).stream()
        .collect(Collectors.toMap(ChatMessage::getId, row -> row, (a, b) -> a, LinkedHashMap::new));
  }

  public static String preview(String content) {
    if (content == null) {
      return "";
    }
    return content.length() <= PREVIEW_LENGTH ? content
        : content.substring(0, PREVIEW_LENGTH) + "…";
  }
}
