package com.astra.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.ConversationQuery;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.api.MessageCommand;
import com.astra.core.api.MessageQuery;
import com.astra.core.api.UserDirectoryQuery;
import com.astra.core.chat.entity.ChatMessage;
import com.astra.core.chat.entity.ChatMessageMention;
import com.astra.core.chat.mapper.ChatMessageDedupeMapper;
import com.astra.core.chat.service.ChatMembershipService;
import com.astra.core.audit.entity.AuditLog;
import com.astra.core.support.CoreMysqlTestBase;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;

/** 生产服务 Bean 在真实 MySQL 下的行为验证（身份/审计/查询/发送幂等）。 */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
class CoreServicesMysqlTest extends CoreMysqlTestBase {

  @Autowired CurrentUserProvider currentUsers;
  @Autowired AuditService audit;
  @Autowired ConversationQuery conversationQuery;
  @Autowired MessageQuery messageQuery;
  @Autowired UserDirectoryQuery directory;
  @Autowired MessageCommand messageCommand;
  @Autowired ChatMembershipService membership;
  @Autowired ChatMessageDedupeMapper dedupeRows;

  @Test
  void requireActiveLoadsFreshStateFromDatabaseAndSignalsDisabledAccounts() {
    assertThat(currentUsers.requireActive(8)).isEqualTo(U008);
    assertThat(currentUsers.requireActive(21).role()).isEqualTo(com.astra.common.security.CurrentUser.Role.ADMIN);

    BusinessException disabled = catchBusiness(() -> currentUsers.requireActive(19));
    assertThat(disabled.code()).isEqualTo(ErrorCode.AUTH_ACCOUNT_DISABLED);
    BusinessException missing = catchBusiness(() -> currentUsers.requireActive(999));
    assertThat(missing.code()).isEqualTo(ErrorCode.UNAUTHORIZED);
  }

  @Test
  void auditAppendWritesAppendOnlyRow() {
    audit.append(U008, new AuditService.Entry(AuditAction.MESSAGE_SENT, AuditTarget.MESSAGE,
        803L, "MA000803", "发送消息 MA000803", AuditService.Result.SUCCESS, "req_services"));
    List<AuditLog> rows = audits.selectList(
        new LambdaQueryWrapper<AuditLog>().eq(AuditLog::getActionType, "MESSAGE_SENT"));
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).getActorId()).isEqualTo(8L);
    assertThat(rows.get(0).getTargetId()).isEqualTo(803L);
    assertThat(rows.get(0).getTargetCode()).isEqualTo("MA000803");
    assertThat(rows.get(0).getResult()).isEqualTo("SUCCESS");
    assertThat(rows.get(0).getRequestId()).isEqualTo("req_services");
    assertThat(rows.get(0).getSummary()).doesNotContain("接续完成");
  }

  @Test
  void conversationQueryEnforcesMembershipAndAdminIsolation() {
    assertThat(conversationQuery.visibleConversationIds(U008)).containsExactly(4L);
    assertThat(conversationQuery.visibleConversationIds(U020)).containsExactly(6L);
    assertThat(conversationQuery.visibleConversationIds(SA01)).isEmpty();

    assertThat(conversationQuery.requireReadable(U008, 4).code()).isEqualTo("C004");
    assertThat(conversationQuery.requireWritable(U008, 4).name()).isEqualTo("传输维护协同群");

    assertThat(catchBusiness(() -> conversationQuery.requireReadable(U020, 4)).code())
        .isEqualTo(ErrorCode.NOT_FOUND);
    assertThat(catchBusiness(() -> conversationQuery.requireWritable(SA01, 4)).code())
        .isEqualTo(ErrorCode.FORBIDDEN);
    assertThat(catchBusiness(() -> conversationQuery.requireReadable(U019, 4)).code())
        .isEqualTo(ErrorCode.AUTH_ACCOUNT_DISABLED);
  }

  @Test
  void messageQueryTrimsByMembershipAndAppliesLimitAndWindow() {
    Map<Long, MessageQuery.Message> visible =
        messageQuery.findVisible(U008, ids(803, 189, 660));
    assertThat(visible.keySet()).containsExactlyInAnyOrder(803L, 660L);

    assertThat(messageQuery.findVisible(U020, ids(803, 189)).keySet()).containsExactly(189L);
    assertThat(messageQuery.findVisible(SA01, ids(803))).isEmpty();

    List<MessageQuery.Message> recent =
        messageQuery.visibleMessages(U008, 4, Set.of(), null, null, 2);
    assertThat(recent).extracting(MessageQuery.Message::id).containsExactly(660L, 803L);

    assertThat(messageQuery.visibleMessages(U008, 4, Set.of(803L), null, null, 10))
        .extracting(MessageQuery.Message::id).containsExactly(803L);
    assertThat(messageQuery.visibleMessages(U008, 4,
        Set.of(), LocalDateTime.of(2026, 11, 3, 11, 0).atZone(ZONE).toOffsetDateTime(), null, 10))
        .extracting(MessageQuery.Message::id).containsExactly(803L);

    assertThat(catchBusiness(() ->
        messageQuery.visibleMessages(U008, 4, Set.of(), null, null, 0)).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(catchBusiness(() ->
        messageQuery.visibleMessages(U020, 4, Set.of(), null, null, 10)).code())
        .isEqualTo(ErrorCode.NOT_FOUND);
  }

  @Test
  void directoryHidesAdminsAndRejectsNonBusinessTargets() {
    Map<Long, UserDirectoryQuery.User> found = directory.findUsers(U008, ids(8, 19, 21));
    assertThat(found.keySet()).containsExactlyInAnyOrder(8L, 19L);
    assertThat(found.get(8L).name()).isEqualTo("张涛");
    assertThat(found.get(19L).status())
        .isEqualTo(com.astra.common.security.CurrentUser.AccountStatus.DISABLED);
    assertThat(directory.findUsers(SA01, ids(8))).isEmpty();

    assertThat(directory.requireActiveBusinessUser(U008, 11).name()).isEqualTo("黄博");
    assertThat(catchBusiness(() -> directory.requireActiveBusinessUser(U008, 19)).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(catchBusiness(() -> directory.requireActiveBusinessUser(U008, 21)).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(catchBusiness(() -> directory.requireActiveBusinessUser(SA01, 8)).code())
        .isEqualTo(ErrorCode.FORBIDDEN);
  }

  @Test
  void sendPersistsMessageMentionsDedupeAndAuditInOneGo() {
    MessageCommand.Result result = messageCommand.send(U008,
        new MessageCommand.Send(4, "请确认复测结果", 660L, ids(11), "svc-key-1", "chat"));

    assertThat(result.deduplicated()).isFalse();
    long id = result.message().id();
    assertThat(result.message().conversationId()).isEqualTo(4L);
    assertThat(result.message().senderId()).isEqualTo(8L);
    assertThat(result.message().replyToMessageId()).isEqualTo(660L);
    assertThat(result.message().mentionedUserIds()).containsExactly(11L);
    assertThat(result.message().code()).isNotBlank();

    assertThat(messages.selectById(id)).isNotNull();
    assertThat(mentions.selectCount(new LambdaQueryWrapper<ChatMessageMention>()
        .eq(ChatMessageMention::getMessageId, id))).isEqualTo(1);
    assertThat(conversations.selectById(4).getLastMessageAt()).isNotNull();
    assertThat(audits.selectCount(new LambdaQueryWrapper<AuditLog>()
        .eq(AuditLog::getActionType, "MESSAGE_SENT"))).isEqualTo(1);
    assertThat(dedupeRows.selectCount(new LambdaQueryWrapper<com.astra.core.chat.entity.ChatMessageDedupe>()
        .eq(com.astra.core.chat.entity.ChatMessageDedupe::getMessageId, id))).isEqualTo(1);
  }

  @Test
  void clientKeyReplayReturnsOriginalAndConflictsOnChangedBinding() {
    MessageCommand.Send command =
        new MessageCommand.Send(4, "同键重放", null, Set.of(), "svc-key-replay", "chat");
    MessageCommand.Result first = messageCommand.send(U008, command);
    MessageCommand.Result replay = messageCommand.send(U008, command);
    assertThat(first.deduplicated()).isFalse();
    assertThat(replay.deduplicated()).isTrue();
    assertThat(replay.message().id()).isEqualTo(first.message().id());
    assertThat(messages.selectCount(new LambdaQueryWrapper<ChatMessage>()
        .eq(ChatMessage::getContent, "同键重放"))).isEqualTo(1);

    BusinessException conflict = catchBusiness(() -> messageCommand.send(U008,
        new MessageCommand.Send(4, "同键重放（改）", null, Set.of(), "svc-key-replay", "chat")));
    assertThat(conflict.code()).isEqualTo(ErrorCode.CONFLICT);

    BusinessException intentConflict = catchBusiness(() -> messageCommand.send(U008,
        new MessageCommand.Send(4, "同键重放", null, Set.of(), "svc-key-replay", "wb:0:")));
    assertThat(intentConflict.code()).isEqualTo(ErrorCode.CONFLICT);

    BusinessException referenceConflict = catchBusiness(() -> messageCommand.send(U008,
        new MessageCommand.Send(4, "同键重放", 803L, Set.of(), "svc-key-replay", "chat")));
    assertThat(referenceConflict.code()).isEqualTo(ErrorCode.CONFLICT);

    BusinessException mentionConflict = catchBusiness(() -> messageCommand.send(U008,
        new MessageCommand.Send(4, "同键重放", null, ids(11), "svc-key-replay", "chat")));
    assertThat(mentionConflict.code()).isEqualTo(ErrorCode.CONFLICT);

    assertThat(messages.selectCount(new LambdaQueryWrapper<ChatMessage>()
        .eq(ChatMessage::getContent, "同键重放"))).isEqualTo(1);
    assertThat(dedupeRows.selectCount(null)).isEqualTo(1);
    assertThat(audits.selectCount(new LambdaQueryWrapper<AuditLog>()
        .eq(AuditLog::getActionType, "MESSAGE_SENT"))).isEqualTo(1);
  }

  @Test
  void contentWindowDeduplicatesWithoutClientKey() {
    MessageCommand.Result first = messageCommand.send(U008,
        new MessageCommand.Send(4, "窗口内重复", null, Set.of(), null, "chat"));
    MessageCommand.Result again = messageCommand.send(U008,
        new MessageCommand.Send(4, "窗口内重复", null, Set.of(), null, "chat"));
    assertThat(again.deduplicated()).isTrue();
    assertThat(again.message().id()).isEqualTo(first.message().id());
    assertThat(messages.selectCount(new LambdaQueryWrapper<ChatMessage>()
        .eq(ChatMessage::getContent, "窗口内重复"))).isEqualTo(1);
  }

  @Test
  void sendRejectsInvalidReferencesMentionsAndActors() {
    assertThat(catchBusiness(() -> messageCommand.send(U008,
        new MessageCommand.Send(4, "跨会话引用", 189L, Set.of(), null, "chat"))).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(catchBusiness(() -> messageCommand.send(U008,
        new MessageCommand.Send(4, "非法提及", null, ids(20), null, "chat"))).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(catchBusiness(() -> messageCommand.send(U008,
        new MessageCommand.Send(4, "停用成员提及", null, ids(19), null, "chat"))).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(catchBusiness(() -> messageCommand.send(U008,
        new MessageCommand.Send(4, "   ", null, Set.of(), null, "chat"))).code())
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(catchBusiness(() -> messageCommand.send(U020,
        new MessageCommand.Send(4, "非成员发送", null, Set.of(), null, "chat"))).code())
        .isEqualTo(ErrorCode.NOT_FOUND);
    assertThat(catchBusiness(() -> messageCommand.send(SA01,
        new MessageCommand.Send(4, "管理员发送", null, Set.of(), null, "chat"))).code())
        .isEqualTo(ErrorCode.FORBIDDEN);
    assertThat(catchBusiness(() -> messageCommand.send(U019,
        new MessageCommand.Send(4, "停用发送", null, Set.of(), null, "chat"))).code())
        .isEqualTo(ErrorCode.AUTH_ACCOUNT_DISABLED);
  }

  @Test
  void membershipServiceReadsMembersAndCounts() {
    assertThat(membership.isMember(4, 8)).isTrue();
    assertThat(membership.isMember(4, 20)).isFalse();
    assertThat(membership.memberUserIds(4)).containsExactly(2L, 8L, 11L);
    assertThat(membership.memberCount(4)).isEqualTo(3);
  }

  private static BusinessException catchBusiness(ThrowingCallable callable) {
    try {
      callable.call();
    } catch (BusinessException ex) {
      return ex;
    } catch (Throwable ex) {
      throw new AssertionError("预期 BusinessException，实际: " + ex, ex);
    }
    throw new AssertionError("预期抛出 BusinessException");
  }
}
