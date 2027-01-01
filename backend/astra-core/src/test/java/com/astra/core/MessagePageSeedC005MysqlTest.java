package com.astra.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.core.api.MessageQuery;
import com.astra.core.support.CoreMysqlTestBase;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * 用真实样例库（database/02_seed_sample.sql）核对 C005 的 1,500 条可见消息：
 * 固定 2026 年 11 月窗口，逐页读取与数据库基准对比 ID、顺序、完整正文与无重漏。
 */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
class MessagePageSeedC005MysqlTest extends CoreMysqlTestBase {
  private static final OffsetDateTime FROM =
      OffsetDateTime.of(2026, 11, 1, 0, 0, 0, 0, ZoneOffset.ofHours(8));
  private static final OffsetDateTime TO =
      OffsetDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZoneOffset.ofHours(8));

  @Autowired MessageQuery messageQuery;
  @Autowired JdbcTemplate jdbc;
  @Autowired DataSource dataSource;

  @Test
  void readsSeedC005FifteenHundredMessagesThroughStablePages() throws Exception {
    Path seed = Path.of("../../database/02_seed_sample.sql").toAbsolutePath().normalize();
    assertThat(Files.exists(seed)).as("样例数据文件：%s", seed).isTrue();
    clearAllTables();
    try (Connection connection = dataSource.getConnection()) {
      ScriptUtils.executeSqlScript(connection,
          new EncodedResource(new FileSystemResource(seed.toFile()), StandardCharsets.UTF_8));
    }
    long total = jdbc.queryForObject(
        "SELECT COUNT(*) FROM chat_message WHERE conversation_id = 5", Long.class);
    assertThat(total).isEqualTo(1500);
    List<Map<String, Object>> baseline = jdbc.queryForList(
        "SELECT id, content FROM chat_message WHERE conversation_id = 5 "
            + "AND sent_at >= ? AND sent_at < ? ORDER BY sent_at DESC, id DESC",
        LocalDateTime.of(2026, 11, 1, 0, 0), LocalDateTime.of(2026, 12, 1, 0, 0));
    assertThat(baseline).hasSize(1500);
    Map<Long, String> expectedIdToContent = new LinkedHashMap<>();
    for (Map<String, Object> row : baseline) {
      expectedIdToContent.put(((Number) row.get("id")).longValue(), (String) row.get("content"));
    }

    List<MessageQuery.Message> collected = new ArrayList<>();
    String cursor = null;
    int pages = 0;
    do {
      MessageQuery.Page page = messageQuery.visiblePage(U002, 5L, FROM, TO, cursor, 100);
      pages++;
      assertThat(page.items()).hasSizeLessThanOrEqualTo(100);
      collected.addAll(page.items());
      cursor = page.nextCursor();
      if (!page.hasMore()) {
        assertThat(page.nextCursor()).isNull();
      } else {
        assertThat(page.nextCursor()).isNotBlank();
      }
    } while (cursor != null && pages < 20);

    assertThat(pages).isEqualTo(15);
    assertThat(collected).hasSize(1500);
    List<Long> actualIds = collected.stream().map(MessageQuery.Message::id).toList();
    assertThat(actualIds).doesNotHaveDuplicates();
    assertThat(actualIds).containsExactlyElementsOf(new ArrayList<>(expectedIdToContent.keySet()));
    for (MessageQuery.Message message : collected) {
      assertThat(message.content()).isEqualTo(expectedIdToContent.get(message.id()));
      assertThat(message.senderName()).isNotBlank();
      assertThat(message.conversationId()).isEqualTo(5L);
    }
    assertThat(actualIds.get(0)).isEqualTo(9945L);
    assertThat(actualIds.get(actualIds.size() - 1)).isEqualTo(161L);

    assertThatThrownBy(() -> messageQuery.visiblePage(U008, 5L, FROM, TO, null, 100))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).code()).isEqualTo(ErrorCode.NOT_FOUND);
  }

  @AfterEach
  void clearSeedData() throws Exception {
    clearAllTables();
  }

  private void clearAllTables() throws Exception {
    try (Connection connection = dataSource.getConnection();
         Statement statement = connection.createStatement()) {
      statement.execute("SET FOREIGN_KEY_CHECKS = 0");
      List<String> tables = new ArrayList<>();
      try (ResultSet rows = statement.executeQuery("SHOW TABLES")) {
        while (rows.next()) {
          String table = rows.getString(1);
          if (!table.equals("flyway_schema_history")) {
            tables.add(table);
          }
        }
      }
      for (String table : tables) {
        statement.execute("TRUNCATE TABLE `" + table + "`");
      }
      statement.execute("SET FOREIGN_KEY_CHECKS = 1");
    }
  }
}
