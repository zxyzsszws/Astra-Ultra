package com.astra.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.astra.core.audit.entity.AuditLog;
import com.astra.core.identity.entity.IamUser;
import com.astra.core.identity.mapper.IamUserMapper;
import com.astra.core.support.CoreMysqlTestBase;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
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

/**
 * 管理员并发变更回归：真实 MySQL 下通过测试代理在 lockActiveAdmins 入口设置同步屏障，
 * 让两位管理员的事务同时进入启用管理员集合查询；验证统一加锁顺序后不出现死锁 500，
 * 只发生一笔 200、一笔 409 CONFLICT，且数据库与审计记录一致。
 */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
@Import(AdminConcurrencyMysqlTest.LockSyncConfiguration.class)
class AdminConcurrencyMysqlTest extends CoreMysqlTestBase {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired LockSyncGate lockSyncGate;

  @BeforeEach
  void disarmLockSyncGate() {
    lockSyncGate.disarm();
  }

  @Test
  void twoAdminsDemotingThemselvesReturnOneSuccessOneConflict() throws Exception {
    makeOnlyTwoNonBuiltinAdmins();
    String tokenU002 = login("U002");
    String tokenU020 = login("U020");
    long auditsBefore = audits.selectCount(null);

    List<ConcurrentResult> results = runConcurrently(
        new ConcurrentCall("U002", tokenU002, "/api/admin/users/2/role", "{\"role\":\"OPS\"}"),
        new ConcurrentCall("U020", tokenU020, "/api/admin/users/20/role", "{\"role\":\"OPS\"}"));

    assertThat(results).extracting(r -> status(r.result())).containsExactlyInAnyOrder(200, 409);
    ConcurrentResult success = withStatus(results, 200);
    ConcurrentResult conflict = withStatus(results, 409);
    assertThat(body(conflict.result()).path("code").asText()).isEqualTo("CONFLICT");

    JsonNode data = body(success.result()).path("data");
    long winnerId = data.path("id").asLong();
    long loserId = winnerId == 2L ? 20L : 2L;
    assertThat(winnerId).isIn(2L, 20L);
    assertThat(data.path("role").asText()).isEqualTo("OPS");
    assertThat(users.selectById(winnerId).getRole()).isEqualTo("OPS");
    assertThat(users.selectById(loserId).getRole()).isEqualTo("ADMIN");
    assertThat(activeAdminCount()).isEqualTo(1);
    assertThat(audits.selectCount(null)).isEqualTo(auditsBefore + 1);
    assertThat(auditCount("ACCOUNT_ROLE_CHANGED", winnerId)).isEqualTo(1);
    assertThat(auditCount("ACCOUNT_ROLE_CHANGED", loserId)).isZero();

    assertThat(adminEndpointStatus(success.token())).isEqualTo(403);
    assertThat(adminEndpointStatus(conflict.token())).isEqualTo(200);
  }

  @Test
  void roleDemotionAndStatusDisableConcurrentlyKeepOneActiveAdminAndOneAudit() throws Exception {
    makeOnlyTwoNonBuiltinAdmins();
    String tokenU002 = login("U002");
    String tokenU020 = login("U020");
    long auditsBefore = audits.selectCount(null);

    List<ConcurrentResult> results = runConcurrently(
        new ConcurrentCall("U002", tokenU002, "/api/admin/users/20/role", "{\"role\":\"OPS\"}"),
        new ConcurrentCall("U020", tokenU020, "/api/admin/users/2/status",
            "{\"status\":\"DISABLED\"}"));

    assertThat(results).extracting(r -> status(r.result())).containsExactlyInAnyOrder(200, 409);
    ConcurrentResult success = withStatus(results, 200);
    ConcurrentResult conflict = withStatus(results, 409);
    assertThat(body(conflict.result()).path("code").asText()).isEqualTo("CONFLICT");

    JsonNode data = body(success.result()).path("data");
    long targetId = data.path("id").asLong();
    if (targetId == 20L) {
      assertThat(data.path("role").asText()).isEqualTo("OPS");
      assertThat(users.selectById(20L).getRole()).isEqualTo("OPS");
      assertThat(users.selectById(20L).getStatus()).isEqualTo("ACTIVE");
      assertThat(users.selectById(2L).getRole()).isEqualTo("ADMIN");
      assertThat(users.selectById(2L).getStatus()).isEqualTo("ACTIVE");
      assertThat(auditCount("ACCOUNT_ROLE_CHANGED", 20L)).isEqualTo(1);
      assertThat(auditCount("ACCOUNT_DISABLED", 2L)).isZero();
      assertThat(adminEndpointStatus(tokenU020)).isEqualTo(403);
      assertThat(adminEndpointStatus(tokenU002)).isEqualTo(200);
    } else {
      assertThat(targetId).isEqualTo(2L);
      assertThat(data.path("status").asText()).isEqualTo("DISABLED");
      assertThat(users.selectById(2L).getStatus()).isEqualTo("DISABLED");
      assertThat(users.selectById(2L).getRole()).isEqualTo("ADMIN");
      assertThat(users.selectById(20L).getRole()).isEqualTo("ADMIN");
      assertThat(users.selectById(20L).getStatus()).isEqualTo("ACTIVE");
      assertThat(auditCount("ACCOUNT_DISABLED", 2L)).isEqualTo(1);
      assertThat(auditCount("ACCOUNT_ROLE_CHANGED", 20L)).isZero();
      assertThat(adminEndpointStatus(tokenU002)).isEqualTo(401);
      assertThat(adminEndpointStatus(tokenU020)).isEqualTo(200);
    }
    assertThat(activeAdminCount()).isEqualTo(1);
    assertThat(audits.selectCount(null)).isEqualTo(auditsBefore + 1);
  }

  /** 仅保留 U002/U020 两名非内置启用管理员，以覆盖自降级/停用并发的最后管理员保护。 */
  private void makeOnlyTwoNonBuiltinAdmins() {
    users.update(null, new LambdaUpdateWrapper<IamUser>().eq(IamUser::getId, 21L)
        .set(IamUser::getRole, "OPS"));
    users.update(null, new LambdaUpdateWrapper<IamUser>().eq(IamUser::getId, 2L)
        .set(IamUser::getRole, "ADMIN").set(IamUser::getStatus, "ACTIVE"));
    users.update(null, new LambdaUpdateWrapper<IamUser>().eq(IamUser::getId, 20L)
        .set(IamUser::getRole, "ADMIN").set(IamUser::getStatus, "ACTIVE"));
    assertThat(activeAdminCount()).isEqualTo(2);
  }

  private List<ConcurrentResult> runConcurrently(ConcurrentCall first, ConcurrentCall second)
      throws Exception {
    lockSyncGate.arm(2);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);
    try {
      Future<MvcResult> firstFuture = pool.submit(() -> {
        start.await();
        return performPatch(first);
      });
      Future<MvcResult> secondFuture = pool.submit(() -> {
        start.await();
        return performPatch(second);
      });
      start.countDown();
      assertThat(lockSyncGate.awaitArrivals(10, TimeUnit.SECONDS))
          .as("两笔管理员请求都到达 lockActiveAdmins 同步点").isTrue();
      assertThat(firstFuture.isDone()).isFalse();
      assertThat(secondFuture.isDone()).isFalse();
      lockSyncGate.release();
      lockSyncGate.disarm();
      return List.of(new ConcurrentResult(first, firstFuture.get(30, TimeUnit.SECONDS)),
          new ConcurrentResult(second, secondFuture.get(30, TimeUnit.SECONDS)));
    } finally {
      lockSyncGate.release();
      lockSyncGate.disarm();
      pool.shutdownNow();
    }
  }

  private MvcResult performPatch(ConcurrentCall call) throws Exception {
    return mvc.perform(patch(call.path())
            .header("Authorization", "Bearer " + call.token())
            .contentType(MediaType.APPLICATION_JSON).content(call.body()))
        .andReturn();
  }

  private ConcurrentResult withStatus(List<ConcurrentResult> results, int status) {
    return results.stream().filter(result -> status(result.result()) == status)
        .findFirst().orElseThrow();
  }

  private int adminEndpointStatus(String token) throws Exception {
    return mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + token))
        .andReturn().getResponse().getStatus();
  }

  private long activeAdminCount() {
    return users.selectCount(new LambdaQueryWrapper<IamUser>()
        .eq(IamUser::getRole, "ADMIN").eq(IamUser::getStatus, "ACTIVE"));
  }

  private long auditCount(String actionType, long targetId) {
    return audits.selectCount(new LambdaQueryWrapper<AuditLog>()
        .eq(AuditLog::getActionType, actionType).eq(AuditLog::getTargetId, targetId));
  }

  private int status(MvcResult result) {
    return result.getResponse().getStatus();
  }

  private JsonNode body(MvcResult result) throws Exception {
    return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
  }

  private String login(String account) throws Exception {
    MvcResult result = mvc.perform(post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"" + account + "\",\"password\":\"" + PASSWORD + "\"}"))
        .andReturn();
    assertThat(status(result)).isEqualTo(200);
    return body(result).at("/data/token").asText();
  }

  record ConcurrentCall(String label, String token, String path, String body) {}

  record ConcurrentResult(ConcurrentCall call, MvcResult result) {
    String token() {
      return call.token();
    }
  }

  /** 两笔请求进入 lockActiveAdmins 时先到达屏障并等待测试放行，再同时执行真实查询。 */
  static final class LockSyncGate {
    private volatile CountDownLatch arrivals;
    private volatile CountDownLatch release;

    void arm(int count) {
      arrivals = new CountDownLatch(count);
      release = new CountDownLatch(1);
    }

    boolean awaitArrivals(long timeout, TimeUnit unit) throws InterruptedException {
      CountDownLatch current = arrivals;
      return current != null && current.await(timeout, unit);
    }

    void arriveAndWait() {
      CountDownLatch currentArrivals = arrivals;
      CountDownLatch currentRelease = release;
      if (currentArrivals == null || currentRelease == null) {
        return;
      }
      currentArrivals.countDown();
      try {
        if (!currentRelease.await(15, TimeUnit.SECONDS)) {
          throw new IllegalStateException("并发同步屏障等待超时");
        }
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(ex);
      }
    }

    void release() {
      CountDownLatch current = release;
      if (current != null) {
        current.countDown();
      }
    }

    void disarm() {
      arrivals = null;
      release = null;
    }
  }

  /**
   * 仅在并发测试上下文中把 IamUserMapper 包成主 Bean：所有方法委托真实 MyBatis Mapper，
   * 只在 lockActiveAdmins 入口插入同步屏障。
   */
  @TestConfiguration(proxyBeanMethods = false)
  static class LockSyncConfiguration {
    @Bean
    LockSyncGate lockSyncGate() {
      return new LockSyncGate();
    }

    @Bean
    @Primary
    IamUserMapper syncIamUserMapper(ApplicationContext context, LockSyncGate gate) {
      IamUserMapper real = null;
      for (String name : context.getBeanNamesForType(IamUserMapper.class)) {
        if (!"syncIamUserMapper".equals(name)) {
          real = context.getBean(name, IamUserMapper.class);
          break;
        }
      }
      if (real == null) {
        throw new IllegalStateException("找不到真实 IamUserMapper Bean");
      }
      IamUserMapper delegate = real;
      return (IamUserMapper) Proxy.newProxyInstance(IamUserMapper.class.getClassLoader(),
          new Class<?>[] {IamUserMapper.class}, (proxy, method, args) -> {
            if ("lockActiveAdmins".equals(method.getName())) {
              gate.arriveAndWait();
            }
            try {
              return method.invoke(delegate, args == null ? new Object[0] : args);
            } catch (InvocationTargetException ex) {
              throw ex.getCause();
            }
          });
    }
  }
}
