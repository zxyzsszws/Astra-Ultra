package com.astra.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.astra.core.api.AuditAction;
import com.astra.core.api.AuditTarget;
import com.astra.core.audit.entity.AuditLog;
import com.astra.core.support.CoreMysqlTestBase;
import com.astra.core.support.CoreTimes;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** M4 管理员用户/审计接口：权限、查询统计、启停、角色、保护规则、旧令牌即时生效。 */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
class AdminHttpMysqlTest extends CoreMysqlTestBase {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;

  @Test
  void adminEndpointsRequireAdminAndReturnUnifiedErrors() throws Exception {
    mvc.perform(get("/api/admin/users"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());
    mvc.perform(get("/api/admin/audit-logs"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    mvc.perform(patch("/api/admin/users/8/status")
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DISABLED\"}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(patch("/api/admin/users/8/role")
            .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
        .andExpect(status().isUnauthorized());

    String businessToken = login("U008");
    mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + businessToken))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());
    mvc.perform(get("/api/admin/audit-logs").header("Authorization", "Bearer " + businessToken))
        .andExpect(status().isForbidden());
    mvc.perform(patch("/api/admin/users/8/status")
            .header("Authorization", "Bearer " + businessToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DISABLED\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(patch("/api/admin/users/8/role")
            .header("Authorization", "Bearer " + businessToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
        .andExpect(status().isForbidden());
    assertThat(users.selectById(8L).getStatus()).isEqualTo("ACTIVE");
    assertThat(users.selectById(8L).getRole()).isEqualTo("OPS");
  }

  @Test
  void userListProvidesGlobalStatsFiltersSearchAndPaging() throws Exception {
    String token = login("SA01");

    MvcResult all = mvc.perform(get("/api/admin/users")
            .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value("OK"))
        .andExpect(jsonPath("$.data.stats.total").value(6))
        .andExpect(jsonPath("$.data.stats.active").value(5))
        .andExpect(jsonPath("$.data.stats.disabled").value(1))
        .andExpect(jsonPath("$.data.stats.roleCounts.FRONTLINE").value(2))
        .andExpect(jsonPath("$.data.stats.roleCounts.OPS").value(2))
        .andExpect(jsonPath("$.data.stats.roleCounts.MANAGER").value(1))
        .andExpect(jsonPath("$.data.stats.roleCounts.ADMIN").value(1))
        .andExpect(jsonPath("$.data.total").value(6))
        .andExpect(jsonPath("$.data.items.length()").value(6))
        .andExpect(jsonPath("$.data.items[1].leaderName").value("李敏"))
        .andReturn();
    JsonNode firstPage = body(all);
    assertThat(firstPage.at("/data/items/5/account").asText()).isEqualTo("SA01");
    assertThat(firstPage.at("/data/items/5/builtin").asBoolean()).isTrue();
    assertThat(firstPage.at("/data/items/5/name").asText()).isEqualTo("系统管理员");

    mvc.perform(get("/api/admin/users")
            .header("Authorization", "Bearer " + token)
            .param("role", "ADMIN").param("status", "ACTIVE")
            .param("page", "1").param("pageSize", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.stats.total").value(6))
        .andExpect(jsonPath("$.data.items[0].id").value(21));

    mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + token)
            .param("q", "张涛"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(8));
    mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + token)
            .param("q", "网络监控中心"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(3));
    mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + token)
            .param("q", "U008"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1));
    mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + token)
            .param("role", "OPS"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(2));
    mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + token)
            .param("page", "2").param("pageSize", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(6))
        .andExpect(jsonPath("$.data.items[0].id").value(11))
        .andExpect(jsonPath("$.data.items[1].id").value(19));

    mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + token)
            .param("page", "0"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + token)
            .param("pageSize", "101"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void statusChangeTakesEffectImmediatelyAndWritesAudit() throws Exception {
    String adminToken = login("SA01");
    MvcResult enabled = mvc.perform(patch("/api/admin/users/19/status")
            .header("Authorization", "Bearer " + adminToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACTIVE\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(19))
        .andExpect(jsonPath("$.data.status").value("ACTIVE"))
        .andReturn();
    String enabledRequestId = body(enabled).at("/requestId").asText();
    assertThat(users.selectById(19L).getStatus()).isEqualTo("ACTIVE");
    AuditLog enabledAudit = singleAudit("ACCOUNT_ENABLED", "U019");
    assertThat(enabledAudit.getActorId()).isEqualTo(21L);
    assertThat(enabledAudit.getRequestId()).isEqualTo(enabledRequestId);
    assertThat(enabledAudit.getSummary()).doesNotContain("密码");

    String u019Token = login("U019");
    mvc.perform(patch("/api/admin/users/19/status")
            .header("Authorization", "Bearer " + adminToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DISABLED\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("DISABLED"));
    mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + u019Token))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DISABLED"));
    assertThat(audits.selectCount(new LambdaQueryWrapper<AuditLog>()
        .eq(AuditLog::getActionType, "ACCOUNT_DISABLED"))).isEqualTo(1);
  }

  @Test
  void roleChangeTakesEffectImmediatelyForOldTokens() throws Exception {
    String adminToken = login("SA01");
    String businessToken = login("U008");

    mvc.perform(patch("/api/admin/users/8/role")
            .header("Authorization", "Bearer " + adminToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.role").value("ADMIN"));
    mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + businessToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.role").value("ADMIN"));
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + businessToken))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    mvc.perform(patch("/api/admin/users/8/role")
            .header("Authorization", "Bearer " + adminToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"OPS\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.role").value("OPS"));
    mvc.perform(get("/api/conversations").header("Authorization", "Bearer " + businessToken))
        .andExpect(status().isOk());
    assertThat(audits.selectCount(new LambdaQueryWrapper<AuditLog>()
        .eq(AuditLog::getActionType, "ACCOUNT_ROLE_CHANGED"))).isEqualTo(2);
  }

  @Test
  void builtInAdminAndCurrentLoginCannotBeDisabled() throws Exception {
    String adminToken = login("SA01");
    mvc.perform(patch("/api/admin/users/2/role")
            .header("Authorization", "Bearer " + adminToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
        .andExpect(status().isOk());
    String secondAdminToken = login("U002");

    mvc.perform(patch("/api/admin/users/21/status")
            .header("Authorization", "Bearer " + secondAdminToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DISABLED\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONFLICT"));
    assertThat(users.selectById(21L).getStatus()).isEqualTo("ACTIVE");

    mvc.perform(patch("/api/admin/users/2/status")
            .header("Authorization", "Bearer " + secondAdminToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DISABLED\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONFLICT"));
    assertThat(users.selectById(2L).getStatus()).isEqualTo("ACTIVE");
    assertThat(audits.selectCount(new LambdaQueryWrapper<AuditLog>()
        .in(AuditLog::getActionType, List.of("ACCOUNT_ENABLED", "ACCOUNT_DISABLED")))).isZero();
  }

  @Test
  void lastActiveAdminCannotBeDemotedOrDisabled() throws Exception {
    String token = login("SA01");
    mvc.perform(patch("/api/admin/users/21/role")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"OPS\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONFLICT"));
    assertThat(users.selectById(21L).getRole()).isEqualTo("ADMIN");

    mvc.perform(patch("/api/admin/users/21/status")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DISABLED\"}"))
        .andExpect(status().isConflict());
    assertThat(users.selectById(21L).getStatus()).isEqualTo("ACTIVE");
    assertThat(audits.selectCount(new LambdaQueryWrapper<AuditLog>()
        .in(AuditLog::getActionType, List.of("ACCOUNT_ROLE_CHANGED", "ACCOUNT_DISABLED")))).isZero();
  }

  @Test
  void invalidRequestsDoNotChangeData() throws Exception {
    String token = login("SA01");
    mvc.perform(patch("/api/admin/users/999/status")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DISABLED\"}"))
        .andExpect(status().isNotFound());
    mvc.perform(patch("/api/admin/users/8/status")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"BROKEN\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(patch("/api/admin/users/8/role")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"SUPER\"}"))
        .andExpect(status().isBadRequest());
    assertThat(users.selectById(8L).getStatus()).isEqualTo("ACTIVE");
    assertThat(users.selectById(8L).getRole()).isEqualTo("OPS");
  }

  @Test
  void auditListSupportsFiltersPagingAndSafeDetail() throws Exception {
    String token = login("SA01");
    mvc.perform(patch("/api/admin/users/19/status")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACTIVE\"}"))
        .andExpect(status().isOk());
    mvc.perform(patch("/api/admin/users/19/status")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DISABLED\"}"))
        .andExpect(status().isOk());
    mvc.perform(patch("/api/admin/users/20/role")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"OPS\"}"))
        .andExpect(status().isOk());

    AuditLog sensitive = new AuditLog();
    sensitive.setOccurredAt(CoreTimes.now());
    sensitive.setActorId(8L);
    sensitive.setActionType(AuditAction.AUTH_LOGIN_FAILED.name());
    sensitive.setTargetType(AuditTarget.USER.name());
    sensitive.setTargetId(8L);
    sensitive.setTargetCode("U008");
    sensitive.setSummary("登录失败测试");
    sensitive.setResult("FAILED");
    sensitive.setRequestId("req_sensitive_detail");
    sensitive.setDetail("{\"changedFields\":[\"role\"],\"status\":\"FAILED\","
        + "\"apiKey\":\"sk-secret-do-not-return\",\"content\":\"消息正文不应出现\","
        + "\"authorization\":\"Bearer secret-token\"}");
    audits.insert(sensitive);
    long auditCountBefore = audits.selectCount(null);
    MvcResult byId = mvc.perform(get("/api/admin/audit-logs")
            .header("Authorization", "Bearer " + token)
            .param("actionType", "AUTH_LOGIN_FAILED")
            .param("q", "req_sensitive_detail"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.items[0].actorId").value(8))
        .andExpect(jsonPath("$.data.items[0].actorName").value("张涛"))
        .andExpect(jsonPath("$.data.items[0].targetType").value("USER"))
        .andExpect(jsonPath("$.data.items[0].targetCode").value("U008"))
        .andExpect(jsonPath("$.data.items[0].detail.changedFields[0]").value("role"))
        .andReturn();
    String raw = byId.getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(raw).doesNotContain("sk-secret-do-not-return")
        .doesNotContain("消息正文不应出现")
        .doesNotContain("secret-token")
        .doesNotContain(token);
    assertThat(audits.selectCount(null)).isEqualTo(auditCountBefore);

    OffsetDateTime now = OffsetDateTime.now(ZoneId.of("Asia/Shanghai"));
    mvc.perform(get("/api/admin/audit-logs")
            .header("Authorization", "Bearer " + token)
            .param("actionType", "ACCOUNT_DISABLED")
            .param("actorId", "21")
            .param("q", "U019")
            .param("from", now.minusMinutes(5).toString())
            .param("to", now.plusMinutes(5).toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.items[0].summary").value("停用账号 U019"))
        .andExpect(jsonPath("$.data.items[0].result").value("SUCCESS"))
        .andExpect(jsonPath("$.data.items[0].requestId").isNotEmpty());

    mvc.perform(get("/api/admin/audit-logs")
            .header("Authorization", "Bearer " + token)
            .param("page", "1").param("pageSize", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(1))
        .andExpect(jsonPath("$.data.page").value(1));
    mvc.perform(get("/api/admin/audit-logs")
            .header("Authorization", "Bearer " + token)
            .param("q", "no-such-audit-keyword"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(0))
        .andExpect(jsonPath("$.data.items.length()").value(0));
    mvc.perform(get("/api/admin/audit-logs")
            .header("Authorization", "Bearer " + token)
            .param("from", now.plusMinutes(5).toString())
            .param("to", now.minusMinutes(5).toString()))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/admin/audit-logs")
            .header("Authorization", "Bearer " + token)
            .param("pageSize", "101"))
        .andExpect(status().isBadRequest());
  }

  private AuditLog singleAudit(String action, String targetCode) {
    List<AuditLog> rows = audits.selectList(new LambdaQueryWrapper<AuditLog>()
        .eq(AuditLog::getActionType, action).eq(AuditLog::getTargetCode, targetCode));
    assertThat(rows).hasSize(1);
    return rows.get(0);
  }

  private JsonNode body(MvcResult result) throws Exception {
    return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
  }

  private String login(String account) throws Exception {
    MvcResult result = mvc.perform(post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"" + account + "\",\"password\":\"" + PASSWORD + "\"}"))
        .andExpect(status().isOk())
        .andReturn();
    return body(result).at("/data/token").asText();
  }
}
