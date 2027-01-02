package com.astra.app;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.MountableFile;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
class DatabaseSmokeTest {
  @Test
  void migrateTwiceThenImportSampleIntoIsolatedDatabase() throws Exception {
    try (var mysql = new MySQLContainer<>("mysql:8.0").withDatabaseName("astra_test");
         var redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379)) {
      mysql.start();
      redis.start();
      var flyway = Flyway.configure()
          .dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()).load();
      flyway.migrate();
      checkApprovalColumn(mysql);
      assertThat(flyway.migrate().migrationsExecuted).isZero();
      var seed = Path.of("../../database/02_seed_sample.sql").toAbsolutePath().normalize();
      mysql.copyFileToContainer(MountableFile.forHostPath(seed), "/tmp/seed.sql");
      var result = mysql.execInContainer("sh", "-c",
          "MYSQL_PWD=\"$MYSQL_PASSWORD\" mysql --default-character-set=utf8mb4 "
              + "-u\"$MYSQL_USER\" \"$MYSQL_DATABASE\" < /tmp/seed.sql");
      assertThat(result.getExitCode()).as(result.getStderr()).isZero();
      try (var conn = DriverManager.getConnection(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
           var query = conn.createStatement();
           var rows = query.executeQuery("SELECT COUNT(*) FROM chat_message")) {
        assertThat(rows.next()).isTrue();
        assertThat(rows.getInt(1)).isEqualTo(10000);
      }

      // Exercise the real server and production authentication against the same migrated database.
      String secret = UUID.randomUUID().toString() + UUID.randomUUID();
      try (var app = SpringApplication.run(AstraApplication.class,
          "--spring.profiles.active=prod",
          "--astra.jwt.secret=" + secret,
          "--astra.security.cors-allowed-origins=" + BearerHttpChecks.ALLOWED_ORIGIN,
          "--server.address=127.0.0.1", "--server.port=0",
          "--spring.datasource.url=" + mysql.getJdbcUrl(),
          "--spring.datasource.username=" + mysql.getUsername(),
          "--spring.datasource.password=" + mysql.getPassword(),
          "--spring.data.redis.host=" + redis.getHost(),
          "--spring.data.redis.port=" + redis.getMappedPort(6379),
          "--spring.data.redis.password=", "--management.health.redis.enabled=true")) {
        int port = ((ServletWebServerApplicationContext) app).getWebServer().getPort();
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/health"))
            .timeout(java.time.Duration.ofSeconds(15)).build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
        try (var connection = DriverManager.getConnection(
            mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())) {
          new BearerHttpChecks(port).verify(connection, secret);
        }
      }
    }
  }

  @Test
  void upgradeV2WithoutChangingDecisionsOrBackfillingProposals() throws Exception {
    try (var mysql = new MySQLContainer<>("mysql:8.0").withDatabaseName("astra_upgrade")) {
      mysql.start();
      Flyway.configure().dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
          .target("2").load().migrate();
      try (var conn = mysql.createConnection(""); var sql = conn.createStatement()) {
        sql.executeUpdate("INSERT INTO iam_department(id,name) VALUES (1,'demo')");
        sql.executeUpdate("INSERT INTO iam_user(id,account,password_hash,name,department_id,role) "
            + "VALUES (1,'demo','unused','demo',1,'OPS')");
        sql.executeUpdate("INSERT INTO agent_session(id,user_id) VALUES (1,1)");
        sql.executeUpdate("INSERT INTO agent_message(id,session_id,message_role,message_content) "
            + "VALUES (1,1,'USER','demo')");
        sql.executeUpdate("INSERT INTO agent_run(id,session_id,user_id,input_message_id) VALUES (1,1,1,1)");
        for (int i = 1; i <= 4; i++) {
          sql.executeUpdate("INSERT INTO agent_tool_call(id,run_id,tool_name,`arguments`,read_only) "
              + "VALUES (" + i + ",1,'create_task',JSON_OBJECT('text','original'),0)");
        }
        sql.executeUpdate("""
            INSERT INTO agent_tool_approval(tool_call_id,user_id,decision,decided_at,expires_at) VALUES
              (1,1,'APPROVED',NOW(),NOW()+INTERVAL 1 DAY),
              (2,1,'REJECTED',NOW(),NOW()+INTERVAL 1 DAY),
              (3,1,NULL,NULL,NOW()-INTERVAL 1 DAY),
              (4,1,NULL,NULL,NOW()+INTERVAL 1 DAY)
            """);
        var flyway = Flyway.configure()
            .dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()).load();
        flyway.migrate();
        checkApprovalColumn(mysql);
        try (var rows = sql.executeQuery("""
            SELECT decision, approved_arguments, expires_at < NOW(),
                   JSON_UNQUOTE(JSON_EXTRACT(c.`arguments`, '$.text'))
            FROM agent_tool_approval a JOIN agent_tool_call c ON a.tool_call_id=c.id ORDER BY c.id
            """)) {
          String[] expected = {"APPROVED", "REJECTED", null, null};
          for (int i = 0; i < expected.length; i++) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString(1)).isEqualTo(expected[i]);
            assertThat(rows.getString(2)).isNull();
            assertThat(rows.getBoolean(3)).isEqualTo(i == 2);
            assertThat(rows.getString(4)).isEqualTo("original");
          }
          assertThat(rows.next()).isFalse();
        }
        assertThat(sql.executeUpdate("UPDATE agent_tool_approval SET decision='APPROVED', "
            + "decided_at=NOW(), approved_arguments=JSON_OBJECT('text','edited') WHERE tool_call_id=4"))
            .isEqualTo(1);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        try (var rows = sql.executeQuery("SELECT JSON_UNQUOTE(JSON_EXTRACT(approved_arguments, '$.text')) "
            + "FROM agent_tool_approval WHERE tool_call_id=4")) {
          assertThat(rows.next()).isTrue();
          assertThat(rows.getString(1)).isEqualTo("edited");
        }
      }
    }
  }

  @Test
  void standaloneSnapshotIncludesNullableJson() throws Exception {
    // The standalone script selects astra and recreates tables. Use only a fresh, separate container.
    try (var mysql = new MySQLContainer<>("mysql:8.0").withDatabaseName("astra")) {
      mysql.start();
      var schema = Path.of("../../database/01_schema.sql").toAbsolutePath().normalize();
      mysql.copyFileToContainer(MountableFile.forHostPath(schema), "/tmp/schema.sql");
      var result = mysql.execInContainer("sh", "-c",
          "MYSQL_PWD=\"$MYSQL_PASSWORD\" mysql -u\"$MYSQL_USER\" < /tmp/schema.sql");
      assertThat(result.getExitCode()).as(result.getStderr()).isZero();
      checkApprovalColumn(mysql);
    }
  }

  private void checkApprovalColumn(MySQLContainer<?> mysql) throws Exception {
    try (var conn = mysql.createConnection(""); var sql = conn.createStatement();
         var rows = sql.executeQuery("""
             SELECT DATA_TYPE, IS_NULLABLE FROM information_schema.columns
             WHERE table_schema=DATABASE() AND table_name='agent_tool_approval'
               AND column_name='approved_arguments'
             """)) {
      assertThat(rows.next()).isTrue();
      assertThat(rows.getString(1)).isEqualTo("json");
      assertThat(rows.getString(2)).isEqualTo("YES");
    }
  }
}
