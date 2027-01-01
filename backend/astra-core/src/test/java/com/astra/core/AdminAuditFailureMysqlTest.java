package com.astra.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.common.security.CurrentUser;
import com.astra.core.admin.service.AdminUserService;
import com.astra.core.api.AuditService;
import com.astra.core.support.CoreMysqlTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/**
 * 账号变更与审计写入同一事务的证据：用一个必然失败的 AuditService 注入生产 AdminUserService，
 * 变更已执行但审计抛出异常时，事务必须回滚账号状态/角色且不留下审计行。
 */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
@Import(AdminAuditFailureMysqlTest.FailingAuditConfiguration.class)
class AdminAuditFailureMysqlTest extends CoreMysqlTestBase {

  @Autowired AdminUserService adminUsers;

  @TestConfiguration(proxyBeanMethods = false)
  static class FailingAuditConfiguration {
    @Bean
    @Primary
    AuditService failingAuditService() {
      return (actor, entry) -> {
        throw new IllegalStateException("audit storage unavailable");
      };
    }
  }

  @Test
  void statusChangeRollsBackWhenAuditWriteFails() {
    assertThatThrownBy(() -> adminUsers.changeStatus(SA01, 8L,
        CurrentUser.AccountStatus.DISABLED, "req_audit_fail_status"))
        .isInstanceOf(IllegalStateException.class);
    assertThat(users.selectById(8L).getStatus()).isEqualTo("ACTIVE");
    assertThat(audits.selectCount(null)).isZero();
  }

  @Test
  void roleChangeRollsBackWhenAuditWriteFails() {
    assertThatThrownBy(() -> adminUsers.changeRole(SA01, 8L,
        CurrentUser.Role.MANAGER, "req_audit_fail_role"))
        .isInstanceOf(IllegalStateException.class);
    assertThat(users.selectById(8L).getRole()).isEqualTo("OPS");
    assertThat(audits.selectCount(null)).isZero();
  }
}
