package com.astra.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.flywaydb.core.Flyway;
import org.testcontainers.containers.MySQLContainer;

final class AgentMysqlSchema {
  private AgentMysqlSchema() {}

  static void migrate(MySQLContainer<?> db) throws Exception {
    var directory = Path.of("../astra-app/src/main/resources/db/migration").toAbsolutePath().normalize();
    assertThat(directory.resolve("V3__approval_arguments.sql")).isRegularFile();
    var flyway = Flyway.configure()
        .dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword())
        .locations("filesystem:" + directory).load();
    flyway.migrate();
    flyway.validate();
    try (var connection = db.createConnection("");
         var statement = connection.createStatement();
         var columns = statement.executeQuery("""
             SELECT DATA_TYPE, IS_NULLABLE FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = 'agent_tool_approval'
               AND column_name = 'approved_arguments'
             """)) {
      assertThat(columns.next()).as("Flyway V3 approved_arguments").isTrue();
      assertThat(columns.getString(1)).isEqualTo("json");
      assertThat(columns.getString(2)).isEqualTo("YES");
    }
  }
}
