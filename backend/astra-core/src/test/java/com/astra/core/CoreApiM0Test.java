package com.astra.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditService;
import com.astra.core.api.AuditTarget;
import com.astra.core.api.MessageCommand;
import com.astra.core.api.MessageQuery;
import com.astra.core.support.CoreApiFixtures;
import com.astra.core.support.CoreApiTestDouble;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

class CoreApiM0Test {

  private final CoreApiTestDouble core = CoreApiFixtures.core();

  @Test
  void currentUserProviderReloadsStatusAndRejectsDisabledAccounts() {
    assertThat(core.requireCurrent()).isEqualTo(CoreApiFixtures.U008);
    assertThat(core.requireActive(CoreApiFixtures.U008.userId()))
        .isEqualTo(CoreApiFixtures.U008);
    assertBusinessError(
        () -> core.requireActive(CoreApiFixtures.U019_DISABLED.userId()),
        ErrorCode.AUTH_ACCOUNT_DISABLED);

    core.setCurrentUser(CoreApiFixtures.U019_DISABLED);
    assertBusinessError(core::requireCurrent, ErrorCode.AUTH_ACCOUNT_DISABLED);
  }

  @Test
  void conversationQueriesRequireActiveMembership() {
    assertThat(core.visibleConversationIds(CoreApiFixtures.U008))
        .containsExactly(CoreApiFixtures.CONVERSATION_4);
    assertThat(core.requireReadable(CoreApiFixtures.U008, CoreApiFixtures.CONVERSATION_4).code())
        .isEqualTo(CoreApiFixtures.CONVERSATION_4_CODE);
    assertThat(core.requireWritable(CoreApiFixtures.U008, CoreApiFixtures.CONVERSATION_4).code())
        .isEqualTo(CoreApiFixtures.CONVERSATION_4_CODE);

    assertThat(core.visibleConversationIds(CoreApiFixtures.U020))
        .containsExactly(CoreApiFixtures.HIDDEN_CONVERSATION_6);
    assertBusinessError(
        () -> core.requireReadable(CoreApiFixtures.U020, CoreApiFixtures.CONVERSATION_4),
        ErrorCode.NOT_FOUND);
    assertBusinessError(
        () -> core.requireWritable(CoreApiFixtures.U020, CoreApiFixtures.CONVERSATION_4),
        ErrorCode.NOT_FOUND);
    assertBusinessError(
        () -> core.requireReadable(CoreApiFixtures.SA01_ADMIN, CoreApiFixtures.CONVERSATION_4),
        ErrorCode.FORBIDDEN);
    assertBusinessError(
        () -> core.requireReadable(CoreApiFixtures.U019_DISABLED,
            CoreApiFixtures.CONVERSATION_4),
        ErrorCode.AUTH_ACCOUNT_DISABLED);
    assertThat(core.visibleConversationIds(CoreApiFixtures.SA01_ADMIN)).isEmpty();
  }

  @Test
  void messageQueriesTrimHiddenMessagesAndRespectLimits() {
    assertThat(core.findVisible(CoreApiFixtures.U008,
        Set.of(CoreApiFixtures.MESSAGE_803, CoreApiFixtures.HIDDEN_MESSAGE_819,
            CoreApiFixtures.HIDDEN_MESSAGE_189)).keySet())
        .containsExactly(CoreApiFixtures.MESSAGE_803);
    assertThat(core.findVisible(CoreApiFixtures.U020,
        Set.of(CoreApiFixtures.MESSAGE_803, CoreApiFixtures.HIDDEN_MESSAGE_819)).keySet())
        .containsExactly(CoreApiFixtures.HIDDEN_MESSAGE_819);
    assertThat(core.findVisible(CoreApiFixtures.SA01_ADMIN,
        Set.of(CoreApiFixtures.MESSAGE_803))).isEmpty();

    List<MessageQuery.Message> page = core.visibleMessages(CoreApiFixtures.U008,
        CoreApiFixtures.CONVERSATION_4, Set.of(), null, null, 10);
    assertThat(page).extracting(MessageQuery.Message::id)
        .containsExactly(CoreApiFixtures.MESSAGE_660, CoreApiFixtures.MESSAGE_803);

    assertThat(core.visibleMessages(CoreApiFixtures.U008, CoreApiFixtures.CONVERSATION_4,
        Set.of(), null, null, 1))
        .extracting(MessageQuery.Message::id)
        .containsExactly(CoreApiFixtures.MESSAGE_803);
    assertThat(core.visibleMessages(CoreApiFixtures.U008, CoreApiFixtures.CONVERSATION_4,
        Set.of(CoreApiFixtures.HIDDEN_MESSAGE_819), null, null, 10)).isEmpty();

    OffsetDateTime from = OffsetDateTime.parse("2026-11-03T11:00:00+08:00");
    assertThat(core.visibleMessages(CoreApiFixtures.U008, CoreApiFixtures.CONVERSATION_4,
        Set.of(), from, null, 10))
        .extracting(MessageQuery.Message::id)
        .containsExactly(CoreApiFixtures.MESSAGE_803);

    assertBusinessError(
        () -> core.visibleMessages(CoreApiFixtures.U008, CoreApiFixtures.CONVERSATION_4,
            Set.of(), null, null, 0),
        ErrorCode.BAD_REQUEST);
    assertBusinessError(
        () -> core.visibleMessages(CoreApiFixtures.U008, CoreApiFixtures.CONVERSATION_4,
            Set.of(), null, null, 101),
        ErrorCode.BAD_REQUEST);
    assertBusinessError(
        () -> core.visibleMessages(CoreApiFixtures.U020, CoreApiFixtures.CONVERSATION_4,
            Set.of(), null, null, 10),
        ErrorCode.NOT_FOUND);
  }

  @Test
  void directoryMarksDisabledUsersAndKeepsAdministratorsOutOfAssignableUsers() {
    assertThat(core.findUsers(CoreApiFixtures.U008, Set.of(8L, 19L, 21L)))
        .containsOnlyKeys(8L, 19L);
    assertThat(core.findUsers(CoreApiFixtures.SA01_ADMIN, Set.of(8L))).isEmpty();

    assertThat(core.requireActiveBusinessUser(CoreApiFixtures.U008, 8L).name())
        .isEqualTo("张涛");
    assertBusinessError(
        () -> core.requireActiveBusinessUser(CoreApiFixtures.U008, 19L),
        ErrorCode.BAD_REQUEST);
    assertBusinessError(
        () -> core.requireActiveBusinessUser(CoreApiFixtures.U008, 21L),
        ErrorCode.BAD_REQUEST);
    assertBusinessError(
        () -> core.requireActiveBusinessUser(CoreApiFixtures.U008, 999L),
        ErrorCode.NOT_FOUND);
    assertBusinessError(
        () -> core.requireActiveBusinessUser(CoreApiFixtures.SA01_ADMIN, 8L),
        ErrorCode.FORBIDDEN);
  }

  @Test
  void sendSucceedsThenReplaysAndRejectsFingerprintConflicts() {
    MessageCommand.Send command = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, "请确认三条专线复测结果",
        CoreApiFixtures.MESSAGE_803, Set.of(CoreApiFixtures.U011.userId()),
        "m0-send-key", "chat");

    MessageCommand.Result first = core.send(CoreApiFixtures.U008, command);
    MessageQuery.Message message = first.message();

    assertThat(first.deduplicated()).isFalse();
    assertThat(message.id()).isGreaterThan(900_000L);
    assertThat(message.conversationId()).isEqualTo(CoreApiFixtures.CONVERSATION_4);
    assertThat(message.senderId()).isEqualTo(CoreApiFixtures.U008.userId());
    assertThat(message.senderName()).isEqualTo("张涛");
    assertThat(message.content()).isEqualTo(command.content());
    assertThat(message.replyToMessageId()).isEqualTo(CoreApiFixtures.MESSAGE_803);
    assertThat(message.mentionedUserIds()).containsExactly(CoreApiFixtures.U011.userId());
    assertThat(message.sentAt()).isEqualTo(CoreApiFixtures.INITIAL_NOW);
    assertThat(core.findVisible(CoreApiFixtures.U008, Set.of(message.id())))
        .containsKey(message.id());

    List<AuditService.Entry> audits = core.audits();
    assertThat(audits).hasSize(1);
    AuditService.Entry audit = audits.get(0);
    assertThat(audit.actionType()).isEqualTo(AuditAction.MESSAGE_SENT);
    assertThat(audit.targetType()).isEqualTo(AuditTarget.MESSAGE);
    assertThat(audit.targetId()).isEqualTo(message.id());
    assertThat(audit.targetCode()).isEqualTo(message.code());
    assertThat(audit.summary()).isEqualTo("发送消息 " + message.code())
        .doesNotContain(command.content());

    MessageCommand.Result replay = core.send(CoreApiFixtures.U008, command);
    assertThat(replay.deduplicated()).isTrue();
    assertThat(replay.message().id()).isEqualTo(message.id());
    assertThat(core.audits()).hasSize(1);

    MessageCommand.Send changedContent = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, command.content() + "（改）",
        command.replyToMessageId(), command.mentionedUserIds(), command.idempotencyKey(),
        command.intent());
    assertBusinessError(
        () -> core.send(CoreApiFixtures.U008, changedContent), ErrorCode.CONFLICT);

    MessageCommand.Send changedIntent = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, command.content(), command.replyToMessageId(),
        command.mentionedUserIds(), command.idempotencyKey(), "wb:0:");
    assertBusinessError(
        () -> core.send(CoreApiFixtures.U008, changedIntent), ErrorCode.CONFLICT);

    assertThat(core.audits()).hasSize(1);
  }

  @Test
  void contentWindowAndClientKeyLifetimeAreIndependent() {
    MessageCommand.Send noKey = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, "窗口内重复文本", null, Set.of(), null, "chat");

    MessageCommand.Result first = core.send(CoreApiFixtures.U008, noKey);
    assertThat(first.deduplicated()).isFalse();

    core.advanceSeconds(30);
    MessageCommand.Send differentIntent = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, noKey.content(), null, Set.of(), null, "wb:0:");
    assertBusinessError(
        () -> core.send(CoreApiFixtures.U008, differentIntent), ErrorCode.CONFLICT);

    MessageCommand.Result insideWindow = core.send(CoreApiFixtures.U008, noKey);
    assertThat(insideWindow.deduplicated()).isTrue();
    assertThat(insideWindow.message().id()).isEqualTo(first.message().id());
    assertThat(core.audits()).hasSize(1);

    core.advanceSeconds(31);
    MessageCommand.Result outsideWindow = core.send(CoreApiFixtures.U008, noKey);
    assertThat(outsideWindow.deduplicated()).isFalse();
    assertThat(outsideWindow.message().id()).isNotEqualTo(first.message().id());
    assertThat(core.audits()).hasSize(2);

    MessageCommand.Send keyed = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, "跨窗口重试文本", null, Set.of(), "m0-key", "chat");
    MessageCommand.Result keyedFirst = core.send(CoreApiFixtures.U008, keyed);
    core.advanceSeconds(61);
    MessageCommand.Result keyedReplay = core.send(CoreApiFixtures.U008, keyed);
    assertThat(keyedReplay.deduplicated()).isTrue();
    assertThat(keyedReplay.message().id()).isEqualTo(keyedFirst.message().id());

    core.advanceSeconds(24 * 3600 + 1);
    MessageCommand.Result afterKeyExpiry = core.send(CoreApiFixtures.U008, keyed);
    assertThat(afterKeyExpiry.deduplicated()).isFalse();
    assertThat(afterKeyExpiry.message().id()).isNotEqualTo(keyedFirst.message().id());
  }

  @Test
  void sendRejectsInactiveActorsInvalidReferencesAndUnavailableMentions() {
    MessageCommand.Send valid = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, "校验发送参数", null, Set.of(), "m0-invalid", "chat");

    assertBusinessError(
        () -> core.send(CoreApiFixtures.U020, valid), ErrorCode.NOT_FOUND);
    assertBusinessError(
        () -> core.send(CoreApiFixtures.SA01_ADMIN, valid), ErrorCode.FORBIDDEN);
    assertBusinessError(
        () -> core.send(CoreApiFixtures.U019_DISABLED, valid), ErrorCode.AUTH_ACCOUNT_DISABLED);

    MessageCommand.Send crossConversationReply = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, "跨会话引用",
        CoreApiFixtures.HIDDEN_MESSAGE_819, Set.of(), null, "chat");
    assertBusinessError(
        () -> core.send(CoreApiFixtures.U008, crossConversationReply),
        ErrorCode.BAD_REQUEST);

    MessageCommand.Send nonMemberMention = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, "非法提及", null,
        Set.of(CoreApiFixtures.U020.userId()), null, "chat");
    assertBusinessError(
        () -> core.send(CoreApiFixtures.U008, nonMemberMention), ErrorCode.BAD_REQUEST);

    MessageCommand.Send disabledMention = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, "停用成员提及", null,
        Set.of(CoreApiFixtures.U019_DISABLED.userId()), null, "chat");
    assertBusinessError(
        () -> core.send(CoreApiFixtures.U008, disabledMention), ErrorCode.BAD_REQUEST);

    MessageCommand.Send blank = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, "   ", null, Set.of(), null, "chat");
    assertBusinessError(
        () -> core.send(CoreApiFixtures.U008, blank), ErrorCode.BAD_REQUEST);

    MessageCommand.Send tooLong = new MessageCommand.Send(
        CoreApiFixtures.CONVERSATION_4, "x".repeat(2001), null, Set.of(), null, "chat");
    assertBusinessError(
        () -> core.send(CoreApiFixtures.U008, tooLong), ErrorCode.BAD_REQUEST);
    assertThat(core.audits()).isEmpty();
  }

  private static void assertBusinessError(ThrowingCallable callable, ErrorCode expected) {
    assertThatThrownBy(callable).isInstanceOfSatisfying(BusinessException.class,
        exception -> assertThat(exception.code()).isEqualTo(expected));
  }
}
