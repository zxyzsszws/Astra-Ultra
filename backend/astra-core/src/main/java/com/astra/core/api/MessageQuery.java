package com.astra.core.api;

import com.astra.common.security.CurrentUser;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface MessageQuery {
  record Message(long id, String code, long conversationId, long senderId, String senderName,
                 String content, OffsetDateTime sentAt, Long replyToMessageId, Set<Long> mentionedUserIds) {}

  /**
   * 稳定快照分页的一页（Iter 3 / #54）。items 按 (sentAt DESC, id DESC) 排列；
   * nextCursor 为下一页不透明游标，末页（hasMore=false）为 null。
   */
  record Page(List<Message> items, String nextCursor, boolean hasMore) {}

  /** Omit inaccessible ids for aggregation. Commands must verify all requested ids are present. */
  Map<Long, Message> findVisible(CurrentUser actor, Set<Long> messageIds);

  /** Most recent matching messages in ascending id order. Empty ids means all, [from,to). */
  List<Message> visibleMessages(CurrentUser actor, long conversationId, Set<Long> messageIds,
                                OffsetDateTime from, OffsetDateTime to, int limit);

  /**
   * 稳定快照分页（#54）：首次请求（cursor 为空）在短事务内按发送同序锁会话行并取当前已提交
   * 最大消息 ID 作为快照上界；后续请求锁定该上界，按 (sentAt DESC, id DESC) 严格从上一页尾之后
   * 读取，每页 1～100 条，逐页重新校验身份与成员权限。
   *
   * <p>首次读取使用独立短事务（REQUIRES_NEW）并在取到上界后立即释放会话锁；调用方不得在已持有
   * 同一会话行锁的外层事务中调用，以免等待自身锁。页面结果与模型调用均不在锁内。
   *
   * @param fromInclusive 窗口起点（含），可空表示不设下限
   * @param toExclusive   窗口终点（不含），可空表示不设上限
   * @param cursor        首页传 null；后续使用上一页返回的 nextCursor
   * @return 一页消息；末页 nextCursor 为 null；消息正文为完整内容
   * @throws UnsupportedOperationException 当前实现不支持稳定分页（不得以不安全默认实现替代）
   */
  default Page visiblePage(CurrentUser actor, long conversationId, OffsetDateTime fromInclusive,
                           OffsetDateTime toExclusive, String cursor, int limit) {
    throw new UnsupportedOperationException("MessageQuery.visiblePage 未实现");
  }
}
