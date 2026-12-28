package com.astra.core.support;

import com.astra.common.security.CurrentUser;
import java.time.OffsetDateTime;
import java.util.Set;

/**
 * Seed-shaped core fixtures for M0 contract tests.
 *
 * <p>Conversation 4 and message 803 mirror database/02_seed_sample.sql. U008 is the active
 * business positive actor, U011 is a member and the sender of message 803, U020 is a non-member
 * of conversation 4, U019 is disabled, and SA01 is the administrator. Message 819 and conversation
 * 6 are the hidden-slice examples.</p>
 */
public final class CoreApiFixtures {

  public static final long CONVERSATION_4 = 4L;
  public static final long HIDDEN_CONVERSATION_6 = 6L;
  public static final long MESSAGE_660 = 660L;
  public static final long MESSAGE_803 = 803L;
  public static final long HIDDEN_MESSAGE_819 = 819L;
  public static final long HIDDEN_MESSAGE_189 = 189L;

  public static final String CONVERSATION_4_CODE = "C004";
  public static final String MESSAGE_803_CODE = "MA000803";
  public static final String MESSAGE_803_CONTENT = "高新现场，接续完成，交监控侧验证";
  public static final OffsetDateTime INITIAL_NOW =
      OffsetDateTime.parse("2026-12-28T10:00:00+08:00");

  public static final CurrentUser U002 = new CurrentUser(2, CurrentUser.Role.OPS, "U002",
      "李敏", 1, CurrentUser.AccountStatus.ACTIVE);
  public static final CurrentUser U007 = new CurrentUser(7, CurrentUser.Role.OPS, "U007",
      "刘洋", 2, CurrentUser.AccountStatus.ACTIVE);
  public static final CurrentUser U008 = new CurrentUser(8, CurrentUser.Role.OPS, "U008",
      "张涛", 2, CurrentUser.AccountStatus.ACTIVE);
  public static final CurrentUser U011 = new CurrentUser(11, CurrentUser.Role.FRONTLINE, "U011",
      "黄博", 3, CurrentUser.AccountStatus.ACTIVE);
  public static final CurrentUser U019_DISABLED = new CurrentUser(19, CurrentUser.Role.FRONTLINE,
      "U019", "吴斌", 5, CurrentUser.AccountStatus.DISABLED);
  public static final CurrentUser U020 = new CurrentUser(20, CurrentUser.Role.MANAGER, "U020",
      "陈强", 5, CurrentUser.AccountStatus.ACTIVE);
  public static final CurrentUser SA01_ADMIN = new CurrentUser(21, CurrentUser.Role.ADMIN,
      "SA01", "系统管理员", 6, CurrentUser.AccountStatus.ACTIVE);

  private CoreApiFixtures() {}

  public static CoreApiTestDouble core() {
    CoreApiTestDouble core = new CoreApiTestDouble();
    core.addUser(U002, "云网运营部")
        .addUser(U007, "网络监控中心")
        .addUser(U008, "网络监控中心")
        .addUser(U011, "传输维护中心")
        .addUser(U019_DISABLED, "政企客户部")
        .addUser(U020, "政企客户部")
        .addUser(SA01_ADMIN, "平台运维");

    core.addConversation(CONVERSATION_4, CONVERSATION_4_CODE, "传输维护协同群",
        2L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L, 17L, 18L);
    core.addConversation(HIDDEN_CONVERSATION_6, "C006", "政企客户服务保障群",
        1L, 2L, 5L, 7L, 9L, 10L, 11L, 16L, 17L, 18L, 19L, 20L);

    core.addMessage(MESSAGE_660, CONVERSATION_4, 11L,
        "高新现场，接续盒进水，共同段受损，需要重新接续",
        OffsetDateTime.parse("2026-11-03T10:08:00+08:00"), null, Set.of());
    core.addMessage(MESSAGE_803, CONVERSATION_4, 11L, MESSAGE_803_CONTENT,
        OffsetDateTime.parse("2026-11-03T11:19:00+08:00"), MESSAGE_660, Set.of());
    core.addMessage(HIDDEN_MESSAGE_819, HIDDEN_CONVERSATION_6, 2L,
        "产业园回访这边，三条线路复测通过，请客户经理分头回访",
        OffsetDateTime.parse("2026-11-03T11:35:00+08:00"), null, Set.of());
    core.addMessage(HIDDEN_MESSAGE_189, HIDDEN_CONVERSATION_6, 7L,
        "客户服务，客户联系人那边谁方便联系",
        OffsetDateTime.parse("2026-11-01T14:32:55+08:00"), null, Set.of());

    core.setCurrentUser(U008).setNow(INITIAL_NOW);
    return core;
  }
}
