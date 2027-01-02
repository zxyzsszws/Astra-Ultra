package com.astra.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.common.security.CurrentUser;
import com.astra.core.api.ConversationQuery;
import com.astra.core.identity.service.JwtTokenService;
import com.astra.core.support.CoreMysqlTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** #53 会话/消息候选搜索、canSend、原文定位与撤权后的权限复核（真实 MySQL + 测试 JWT 链）。 */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
@Import(MessageCandidatesHttpMysqlTest.CanSendConfiguration.class)
class MessageCandidatesHttpMysqlTest extends CoreMysqlTestBase {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired CanSendSwitch canSendSwitch;
  @Autowired JwtTokenService jwtTokens;

  @AfterEach
  void resetReadOnlySwitch() {
    canSendSwitch.setReadOnlyConversation(null);
  }

  @Test
  void messageCandidatesSearchByCodeContentAndConversation() throws Exception {
    String u008 = login("U008");
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("q", "MA000803"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.items[0].type").value("MESSAGE"))
        .andExpect(jsonPath("$.data.items[0].id").value(803))
        .andExpect(jsonPath("$.data.items[0].code").value("MA000803"))
        .andExpect(jsonPath("$.data.items[0].label").value("高新现场，接续完成，交监控侧验证"))
        .andExpect(jsonPath("$.data.items[0].conversationId").value(4))
        .andExpect(jsonPath("$.data.items[0].conversationName").value("传输维护协同群"))
        .andExpect(jsonPath("$.data.items[0].senderName").value("黄博"))
        .andExpect(jsonPath("$.data.items[0].sentAt").isNotEmpty());

    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("q", "共同段"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(660));

    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("conversationId", "4").param("q", "高新现场"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(2))
        .andExpect(jsonPath("$.data.items[0].id").value(803))
        .andExpect(jsonPath("$.data.items[1].id").value(660));

    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("conversationId", "6"))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("q", "客户"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(0))
        .andExpect(jsonPath("$.data.items.length()").value(0));

    String u020 = login("U020");
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u020)
            .param("q", "客户"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(189))
        .andExpect(jsonPath("$.data.items[0].conversationId").value(6))
        .andExpect(jsonPath("$.data.items[0].conversationName").value("政企客户服务保障群"))
        .andExpect(jsonPath("$.data.items[0].senderName").value("吴斌"));
  }

  @Test
  void candidatesFilterPermissionsBeforeCountingPagingAndExcerpt() throws Exception {
    String longContent = "同刻消息" + "长正文".repeat(40);
    message(804, "MA000804", 4, 11, longContent, LocalDateTime.of(2026, 11, 3, 11, 19), null);
    message(805, "MA000805", 6, 19, "同刻消息仅另一会话可见", LocalDateTime.of(2026, 11, 3, 11, 19), null);

    String u008 = login("U008");
    MvcResult first = mvc.perform(get("/api/messages/candidates")
            .header("Authorization", "Bearer " + u008))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(3))
        .andExpect(jsonPath("$.data.items.length()").value(3))
        .andExpect(jsonPath("$.data.items[0].id").value(804))
        .andExpect(jsonPath("$.data.items[1].id").value(803))
        .andExpect(jsonPath("$.data.items[2].id").value(660))
        .andReturn();
    JsonNode label = json.readTree(first.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .at("/data/items/0/label");
    assertThat(label.asText()).hasSize(61).endsWith("…");

    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("q", "同刻消息"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(804));

    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("page", "2").param("pageSize", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(3))
        .andExpect(jsonPath("$.data.page").value(2))
        .andExpect(jsonPath("$.data.pageSize").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(803));

    String u020 = login("U020");
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u020)
            .param("q", "同刻消息"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(805));
  }

  @Test
  void candidatesValidateInputsAndEnforceAuthorization() throws Exception {
    mvc.perform(get("/api/messages/candidates"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());
    mvc.perform(get("/api/messages/candidates")
            .header("Authorization", "Bearer " + jwtTokens.issue(19).token()))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DISABLED"));
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + login("SA01")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    String u008 = login("U008");
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("page", "0"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("pageSize", "101"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("q", "字".repeat(101)))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("conversationId", "0"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("conversationId", "999"))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("conversationId", "6"))
        .andExpect(status().isNotFound());
  }

  @Test
  void conversationSearchByCodeNamePagingAndCanSend() throws Exception {
    conversation(7, "C007", "GROUP", "传输维护协同群", null);
    member(7, 8);
    String u008 = login("U008");
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + u008)
            .param("q", "传输维护"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(2))
        .andExpect(jsonPath("$.data.items[*].canSend").value(
            org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(true))));
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + u008)
            .param("q", "c007"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(7))
        .andExpect(jsonPath("$.data.items[0].canSend").value(true));
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + u008)
            .param("q", "C004"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(4))
        .andExpect(jsonPath("$.data.items[0].canSend").value(true));
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + u008)
            .param("q", "C006"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(0));
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + u008)
            .param("page", "0"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + u008)
            .param("pageSize", "101"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + u008)
            .param("filter", "bogus"))
        .andExpect(status().isBadRequest());

    mvc.perform(get("/api/conversations/4").header("Authorization", "Bearer " + u008))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.canSend").value(true));

    canSendSwitch.setReadOnlyConversation(4L);
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + u008)
            .param("q", "C004"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].id").value(4))
        .andExpect(jsonPath("$.data.items[0].canSend").value(false));
    mvc.perform(get("/api/conversations/4").header("Authorization", "Bearer " + u008))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.canSend").value(false));
    mvc.perform(get("/api/messages/803").header("Authorization", "Bearer " + u008))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.conversation.canSend").value(false));
  }

  @Test
  void messageContextLocatesAnchorWithReplyAndMentionsAndRechecksMembership() throws Exception {
    String u008 = login("U008");
    mvc.perform(get("/api/messages/803").header("Authorization", "Bearer " + u008))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.anchor.id").value(803))
        .andExpect(jsonPath("$.data.anchor.replyTo.messageId").value(660))
        .andExpect(jsonPath("$.data.anchor.replyTo.senderName").value("黄博"))
        .andExpect(jsonPath("$.data.anchor.mentions[0].id").value(8))
        .andExpect(jsonPath("$.data.conversation.id").value(4))
        .andExpect(jsonPath("$.data.conversation.name").value("传输维护协同群"))
        .andExpect(jsonPath("$.data.conversation.canSend").value(true))
        .andExpect(jsonPath("$.data.before[0].id").value(660));

    mvc.perform(get("/api/messages/803").header("Authorization", "Bearer " + u008)
            .param("before", "51"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/messages/803").header("Authorization", "Bearer " + u008)
            .param("before", "0").param("after", "0"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.before.length()").value(0))
        .andExpect(jsonPath("$.data.after.length()").value(0));

    mvc.perform(get("/api/messages/803").header("Authorization", "Bearer " + login("U020")))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/messages/803").header("Authorization", "Bearer " + login("SA01")))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/messages/803")
            .header("Authorization", "Bearer " + jwtTokens.issue(19).token()))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DISABLED"));

    members.delete(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<
        com.astra.core.chat.entity.ChatConversationMember>()
        .eq(com.astra.core.chat.entity.ChatConversationMember::getConversationId, 4L)
        .eq(com.astra.core.chat.entity.ChatConversationMember::getUserId, 8L));
    MvcResult revoked = mvc.perform(get("/api/messages/803")
            .header("Authorization", "Bearer " + u008))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"))
        .andReturn();
    String revokedBody = revoked.getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(revokedBody).doesNotContain("高新现场");
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("q", "MA000803"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(0));
    mvc.perform(get("/api/messages/candidates").header("Authorization", "Bearer " + u008)
            .param("conversationId", "4"))
        .andExpect(status().isNotFound());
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

  static final class CanSendSwitch {
    private final AtomicReference<Long> readOnlyConversation = new AtomicReference<>();

    void setReadOnlyConversation(Long conversationId) {
      readOnlyConversation.set(conversationId);
    }

    boolean isReadOnly(long conversationId) {
      return Long.valueOf(conversationId).equals(readOnlyConversation.get());
    }
  }

  /** 测试专用：包装真实 ConversationQuery，仅为指定会话让 requireWritable 失败以验证 canSend=false。 */
  @TestConfiguration(proxyBeanMethods = false)
  static class CanSendConfiguration {
    @Bean
    CanSendSwitch canSendSwitch() {
      return new CanSendSwitch();
    }

    @Bean
    @Primary
    ConversationQuery switchableConversationQuery(ApplicationContext context, CanSendSwitch sw) {
      ConversationQuery real = null;
      for (String name : context.getBeanNamesForType(ConversationQuery.class)) {
        if (!"switchableConversationQuery".equals(name)) {
          real = context.getBean(name, ConversationQuery.class);
          break;
        }
      }
      if (real == null) {
        throw new IllegalStateException("找不到真实 ConversationQuery Bean");
      }
      ConversationQuery delegate = real;
      return new ConversationQuery() {
        @Override
        public Set<Long> visibleConversationIds(CurrentUser actor) {
          return delegate.visibleConversationIds(actor);
        }

        @Override
        public Conversation requireReadable(CurrentUser actor, long conversationId) {
          return delegate.requireReadable(actor, conversationId);
        }

        @Override
        public Conversation requireWritable(CurrentUser actor, long conversationId) {
          Conversation conversation = delegate.requireWritable(actor, conversationId);
          if (sw.isReadOnly(conversationId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "会话当前只读");
          }
          return conversation;
        }
      };
    }
  }
}
