package com.astra.core.support;

import com.astra.common.security.CurrentUser;
import com.astra.core.audit.mapper.AuditLogMapper;
import com.astra.core.chat.entity.ChatConversation;
import com.astra.core.chat.entity.ChatConversationMember;
import com.astra.core.chat.entity.ChatMessage;
import com.astra.core.chat.entity.ChatMessageMention;
import com.astra.core.chat.mapper.ChatConversationMapper;
import com.astra.core.chat.mapper.ChatConversationMemberMapper;
import com.astra.core.chat.mapper.ChatMessageMapper;
import com.astra.core.chat.mapper.ChatMessageMentionMapper;
import com.astra.core.chat.mapper.ChatMessageDedupeMapper;
import com.astra.core.identity.entity.IamDepartment;
import com.astra.core.identity.entity.IamUser;
import com.astra.core.identity.mapper.IamDepartmentMapper;
import com.astra.core.identity.mapper.IamUserMapper;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 真实 MySQL 8 + Redis 7 的 core 集成测试基类：Flyway 按 app 的正式迁移建表，
 * 每个用例前清库并写入与样例数据同口径的固定夹具（会话 4、消息 803、U008/U020/U019/SA01）。
 * 需 -Dastra.containers=true 启用。
 */
@SpringBootTest(classes = com.astra.core.CoreTestApplication.class)
@AutoConfigureMockMvc
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
public abstract class CoreMysqlTestBase {
  protected static final String PASSWORD = "Astra@2026";
  protected static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

  protected static final CurrentUser U002 = new CurrentUser(2, CurrentUser.Role.OPS, "U002",
      "李敏", 1, CurrentUser.AccountStatus.ACTIVE);
  protected static final CurrentUser U008 = new CurrentUser(8, CurrentUser.Role.OPS, "U008",
      "张涛", 2, CurrentUser.AccountStatus.ACTIVE);
  protected static final CurrentUser U011 = new CurrentUser(11, CurrentUser.Role.FRONTLINE, "U011",
      "黄博", 3, CurrentUser.AccountStatus.ACTIVE);
  protected static final CurrentUser U019 = new CurrentUser(19, CurrentUser.Role.FRONTLINE, "U019",
      "吴斌", 2, CurrentUser.AccountStatus.DISABLED);
  protected static final CurrentUser U020 = new CurrentUser(20, CurrentUser.Role.MANAGER, "U020",
      "陈强", 2, CurrentUser.AccountStatus.ACTIVE);
  protected static final CurrentUser SA01 = new CurrentUser(21, CurrentUser.Role.ADMIN, "SA01",
      "系统管理员", 6, CurrentUser.AccountStatus.ACTIVE);

  static final MySQLContainer<?> MYSQL =
      new MySQLContainer<>("mysql:8.0").withDatabaseName("astra_core_test");
  static final GenericContainer<?> REDIS =
      new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
  private static volatile boolean containersStarted;
  private static volatile String passwordHash;

  @Autowired protected IamUserMapper users;
  @Autowired protected IamDepartmentMapper departments;
  @Autowired protected ChatConversationMapper conversations;
  @Autowired protected ChatConversationMemberMapper members;
  @Autowired protected ChatMessageMapper messages;
  @Autowired protected ChatMessageMentionMapper mentions;
  @Autowired protected ChatMessageDedupeMapper dedupes;
  @Autowired protected AuditLogMapper audits;

  @BeforeAll
  static void startContainers() {
    if (!containersStarted) {
      MYSQL.start();
      REDIS.start();
      containersStarted = true;
    }
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl()
        + (MYSQL.getJdbcUrl().contains("?") ? "&" : "?") + "serverTimezone=Asia/Shanghai");
    registry.add("spring.datasource.username", MYSQL::getUsername);
    registry.add("spring.datasource.password", MYSQL::getPassword);
    registry.add("spring.flyway.locations",
        () -> "filesystem:../astra-app/src/main/resources/db/migration");
    registry.add("spring.data.redis.host", REDIS::getHost);
    registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    registry.add("astra.jwt.secret", () -> "core-test-only-jwt-secret-0123456789abcdef");
  }

  @BeforeEach
  void resetFixtures() {
    dedupes.delete(null);
    mentions.delete(null);
    messages.delete(null);
    members.delete(null);
    conversations.delete(null);
    audits.delete(null);
    users.delete(null);
    departments.delete(null);
    insertFixtures();
  }

  private void insertFixtures() {
    department(1, "云网运营部");
    department(2, "网络监控中心");
    department(3, "传输维护中心");
    department(6, "平台运维");

    user(2, "U002", "李敏", 1, "运维主管", "OPS", "ACTIVE", null, false);
    user(8, "U008", "张涛", 2, "监控工程师", "OPS", "ACTIVE", 2L, false);
    user(11, "U011", "黄博", 3, "现场维护工程师", "FRONTLINE", "ACTIVE", 2L, false);
    user(19, "U019", "吴斌", 2, "值班工程师", "FRONTLINE", "DISABLED", 2L, false);
    user(20, "U020", "陈强", 2, "中心主任", "MANAGER", "ACTIVE", null, false);
    user(21, "SA01", "系统管理员", 6, "平台运维", "ADMIN", "ACTIVE", null, true);

    conversation(4, "C004", "GROUP", "传输维护协同群", null);
    member(4, 2);
    member(4, 8);
    member(4, 11);
    conversation(6, "C006", "GROUP", "政企客户服务保障群", null);
    member(6, 19);
    member(6, 20);

    message(660, "MA000660", 4, 11, "高新现场，接续盒进水，共同段受损，需要重新接续",
        LocalDateTime.of(2026, 11, 3, 10, 8), null);
    message(803, "MA000803", 4, 11, "高新现场，接续完成，交监控侧验证",
        LocalDateTime.of(2026, 11, 3, 11, 19), 660L);
    mention(803, 8);
    message(189, "MA000189", 6, 19, "客户服务，客户联系人那边谁方便联系",
        LocalDateTime.of(2026, 11, 1, 14, 32), null);
  }

  protected void department(long id, String name) {
    IamDepartment row = new IamDepartment();
    row.setId(id);
    row.setName(name);
    row.setSortOrder((int) id);
    departments.insert(row);
  }

  protected void user(long id, String account, String name, long departmentId, String position,
                      String role, String status, Long leaderId, boolean builtin) {
    IamUser row = new IamUser();
    row.setId(id);
    row.setAccount(account);
    row.setPasswordHash(passwordHash());
    row.setName(name);
    row.setDepartmentId(departmentId);
    row.setPosition(position);
    row.setRole(role);
    row.setStatus(status);
    row.setLeaderId(leaderId);
    row.setIsBuiltin(builtin);
    users.insert(row);
  }

  protected void conversation(long id, String code, String type, String name, String directKey) {
    ChatConversation row = new ChatConversation();
    row.setId(id);
    row.setCode(code);
    row.setConversationType(type);
    row.setName(name);
    row.setDirectKey(directKey);
    row.setCreatedBy(null);
    conversations.insert(row);
  }

  protected void member(long conversationId, long userId) {
    ChatConversationMember row = new ChatConversationMember();
    row.setConversationId(conversationId);
    row.setUserId(userId);
    row.setJoinedAt(LocalDateTime.of(2026, 11, 1, 8, 0));
    members.insert(row);
  }

  protected void message(long id, String code, long conversationId, long senderId, String content,
                         LocalDateTime sentAt, Long replyTo) {
    ChatMessage row = new ChatMessage();
    row.setId(id);
    row.setCode(code);
    row.setConversationId(conversationId);
    row.setSenderId(senderId);
    row.setContent(content);
    row.setSentAt(sentAt);
    row.setReplyToMessageId(replyTo);
    messages.insert(row);
  }

  protected void mention(long messageId, long mentionedUserId) {
    ChatMessageMention row = new ChatMessageMention();
    row.setMessageId(messageId);
    row.setMentionedUserId(mentionedUserId);
    mentions.insert(row);
  }

  protected String passwordHash() {
    if (passwordHash == null) {
      synchronized (CoreMysqlTestBase.class) {
        if (passwordHash == null) {
          passwordHash = new BCryptPasswordEncoder().encode(PASSWORD);
        }
      }
    }
    return passwordHash;
  }

  protected static void awaitUntil(java.util.function.BooleanSupplier condition)
      throws InterruptedException {
    long deadline = System.currentTimeMillis() + 5000L;
    while (!condition.getAsBoolean()) {
      if (System.currentTimeMillis() > deadline) {
        throw new AssertionError("等待条件超时");
      }
      Thread.sleep(10L);
    }
  }

  protected static Set<Long> ids(long... values) {
    return java.util.Arrays.stream(values).boxed().collect(java.util.stream.Collectors.toSet());
  }
}
