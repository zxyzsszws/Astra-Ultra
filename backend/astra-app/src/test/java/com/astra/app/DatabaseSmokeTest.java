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
}
