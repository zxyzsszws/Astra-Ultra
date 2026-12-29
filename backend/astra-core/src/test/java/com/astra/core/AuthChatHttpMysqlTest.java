package com.astra.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.astra.core.chat.service.ChatEventBus;
import com.astra.core.chat.service.ChatStreamService;
import com.astra.core.identity.service.JwtTokenService;
import com.astra.core.support.CoreMysqlTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 认证/角色隔离/错误信封/幂等重放/SSE 建流与提交后推送的 HTTP 级验证（真实 MySQL + Redis）。 */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
class AuthChatHttpMysqlTest extends CoreMysqlTestBase {
  private static final String TEST_SECRET = "core-test-only-jwt-secret-0123456789abcdef";

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired ChatStreamService streams;
  @Autowired ChatEventBus bus;
  @Autowired JwtTokenService jwtTokens;

  @Test
  void loginSucceedsAndReturnsTokenAndProfile() throws Exception {
    MvcResult result = mvc.perform(post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"U008\",\"password\":\"" + PASSWORD + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value("OK"))
        .andExpect(jsonPath("$.requestId").isNotEmpty())
        .andExpect(jsonPath("$.data.token").isNotEmpty())
        .andExpect(jsonPath("$.data.expiresAt").isNotEmpty())
        .andExpect(jsonPath("$.data.user.id").value(8))
        .andExpect(jsonPath("$.data.user.account").value("U008"))
        .andExpect(jsonPath("$.data.user.role").value("OPS"))
        .andReturn();
    JsonNode body = json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    String token = body.at("/data/token").asText();
    mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(8))
        .andExpect(jsonPath("$.data.departmentName").value("网络监控中心"));
  }

  @Test
  void loginFailuresAreUnifiedWhileDisabledAccountsGetDedicatedCode() throws Exception {
    mvc.perform(post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"U008\",\"password\":\"wrong-password\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.message").value("账号或密码错误"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());

    mvc.perform(post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"NOPE\",\"password\":\"" + PASSWORD + "\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.message").value("账号或密码错误"));

    mvc.perform(post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"U019\",\"password\":\"" + PASSWORD + "\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DISABLED"))
        .andExpect(jsonPath("$.message").value("账号已停用，请联系系统管理员"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());
  }

  @Test
  void meDistinguishesMissingInvalidExpiredAndDisabledTokens() throws Exception {
    mvc.perform(get("/api/auth/me"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());

    mvc.perform(get("/api/auth/me").header("Authorization", "Bearer not-a-jwt"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

    String expired = Jwts.builder()
        .subject("8")
        .issuedAt(Date.from(Instant.now().minusSeconds(7200)))
        .expiration(Date.from(Instant.now().minusSeconds(3600)))
        .signWith(Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8)))
        .compact();
    mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + expired))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("TOKEN_EXPIRED"));

    String disabledToken = jwtTokens.issue(19).token();
    mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + disabledToken))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DISABLED"));
  }

  @Test
  void adminIsRejectedFromBusinessEndpointsBeforeEstablishingStreams() throws Exception {
    String adminToken = login("SA01");
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());
    mvc.perform(get("/api/chat/stream").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  void unauthenticatedStreamRequestIsRejectedWithoutEstablishing() throws Exception {
    mvc.perform(get("/api/chat/stream"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());
  }

  @Test
  void nonMemberCannotSeeConversationAndListIsTrimmed() throws Exception {
    String token = login("U008");
    mvc.perform(get("/api/conversations/6").header("Authorization", "Bearer " + token))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(4))
        .andExpect(jsonPath("$.data.items[0].code").value("C004"))
        .andExpect(jsonPath("$.data.items[0].memberCount").value(3))
        .andExpect(jsonPath("$.data.items[0].hasMention").value(true));
  }

  @Test
  void sendMessageReplaysWithSameKeyAndRejectsChangedBinding() throws Exception {
    String token = login("U008");
    String body = "{\"content\":\"HTTP 幂等测试\",\"replyToMessageId\":803,\"mentionedUserIds\":[11]}";
    MvcResult first = mvc.perform(post("/api/conversations/4/messages")
            .header("Authorization", "Bearer " + token)
            .header("X-Idempotency-Key", "http-key-1")
            .contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.deduplicated").value(false))
        .andExpect(jsonPath("$.data.message.conversationId").value(4))
        .andExpect(jsonPath("$.data.message.replyTo.messageId").value(803))
        .andExpect(jsonPath("$.data.message.mentions[0].id").value(11))
        .andReturn();
    long messageId = json.readTree(first.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .at("/data/message/id").asLong();

    mvc.perform(post("/api/conversations/4/messages")
            .header("Authorization", "Bearer " + token)
            .header("X-Idempotency-Key", "http-key-1")
            .contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.deduplicated").value(true))
        .andExpect(jsonPath("$.data.message.id").value(messageId));

    mvc.perform(post("/api/conversations/4/messages")
            .header("Authorization", "Bearer " + token)
            .header("X-Idempotency-Key", "http-key-1")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"content\":\"HTTP 幂等测试（改）\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONFLICT"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());
  }

  @Test
  void invalidSendInputsAreRejectedAsValidationErrors() throws Exception {
    String token = login("U008");
    mvc.perform(post("/api/conversations/4/messages")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"content\":\"   \"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/conversations/4/messages")
            .header("Authorization", "Bearer " + token)
            .param("beforeId", "660").param("afterId", "803"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void sseStreamEstablishesAndDeliversCommittedMessageEvents() throws Exception {
    String token = login("U008");
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    AtomicReference<Throwable> failure = new AtomicReference<>();
    Thread worker = new Thread(() -> {
      try {
        streams.stream(8, out);
      } catch (Exception ex) {
        failure.set(ex);
      }
    }, "sse-stream-worker");
    worker.setDaemon(true);
    worker.start();
    try {
      awaitUntil(() -> bus.subscriberCount(8) == 1);
      mvc.perform(post("/api/conversations/4/messages")
              .header("Authorization", "Bearer " + token)
              .contentType(MediaType.APPLICATION_JSON)
              .content("{\"content\":\"SSE 推送验证\"}"))
          .andExpect(status().isOk());
      awaitUntil(() -> out.toString(StandardCharsets.UTF_8).contains("message.created"));

      String content = out.toString(StandardCharsets.UTF_8);
      assertThat(content).startsWith(": connected");
      assertThat(content).contains("event: message.created");
      assertThat(content).contains("event: conversation.updated");
      JsonNode payload = json.readTree(content.substring(content.indexOf("data: ") + 6,
          content.indexOf("\n", content.indexOf("data: ")))).at("/payload");
      assertThat(payload.get("conversationId").asLong()).isEqualTo(4L);
      assertThat(payload.get("senderId").asLong()).isEqualTo(8L);
      assertThat(payload.get("messageId").asLong()).isPositive();
      assertThat(payload.get("sentAt").asText()).isNotBlank();
    } finally {
      worker.interrupt();
      worker.join(3000);
    }
    assertThat(failure.get()).isNull();
    awaitUntil(() -> bus.subscriberCount(8) == 0);
  }

  private String login(String account) throws Exception {
    MvcResult result = mvc.perform(post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"" + account + "\",\"password\":\"" + PASSWORD + "\"}"))
        .andExpect(status().isOk())
        .andReturn();
    return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .at("/data/token").asText();
  }
}
