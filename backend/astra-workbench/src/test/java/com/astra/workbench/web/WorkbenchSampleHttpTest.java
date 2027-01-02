package com.astra.workbench.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import com.astra.core.api.CurrentUserProvider;
import com.astra.workbench.WorkbenchTestApplication;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

/** Real controller, Jackson, workbench and core queries. Only the app's bearer identity is supplied. */
@EnabledIfSystemProperty(named = "astra.containers", matches = "true")
@Testcontainers
@SpringBootTest(classes = WorkbenchTestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WorkbenchSampleHttpTest {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");
    private static final String PASSWORD = UUID.randomUUID().toString();

    @Autowired TestRestTemplate http;
    @SpyBean CurrentUserProvider users;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.flyway.locations", () -> "filesystem:../astra-app/src/main/resources/db/migration");
        registry.add("astra.jwt.secret", () -> PASSWORD + PASSWORD);
        registry.add("spring.security.user.password", () -> PASSWORD);
        registry.add("server.address", () -> "127.0.0.1");
    }

    @BeforeAll
    static void importAfterMigration(@Autowired Flyway flyway) throws Exception {
        assertThat(flyway.info().pending()).isEmpty();
        Path seed = Path.of("../../database/02_seed_sample.sql").toAbsolutePath().normalize();
        MYSQL.copyFileToContainer(MountableFile.forHostPath(seed), "/tmp/sample.sql");
        var result = MYSQL.execInContainer("sh", "-c", "MYSQL_PWD=\"$MYSQL_PASSWORD\" "
            + "mysql --default-character-set=utf8mb4 -u\"$MYSQL_USER\" \"$MYSQL_DATABASE\" < /tmp/sample.sql");
        assertThat(result.getExitCode()).isZero();
    }

    private JsonNode get(long userId, String path) {
        doReturn(users.requireActive(userId)).when(users).requireCurrent();
        var response = http.withBasicAuth("user", PASSWORD)
            .getForEntity("/api/workbench/" + path, JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().required("code").asText()).isEqualTo("OK");
        return response.getBody().required("data");
    }

    @ParameterizedTest
    @ValueSource(ints = {32, 33})
    void independentQuestionRetainsNullableParentButOmitsAbsentUpdate(int id) {
        JsonNode detail = get(8, "items/question/" + id);
        assertThat(detail.required("itemId").asInt()).isEqualTo(id);
        assertThat(detail.required("eventId").isNull()).isTrue();
        assertThat(detail.required("questions").size()).isOne();
        JsonNode question = detail.get("questions").get(0);
        assertThat(question.required("id").asInt()).isEqualTo(id);
        assertThat(question.required("eventId").isNull()).isTrue();
        assertThat(question.required("eventCode").isNull()).isTrue();
        assertThat(detail.has("updatedAt")).isFalse();
    }

    @Test
    void eventFourKeepsSharedEvidenceSeparateFromActualReplies() {
        JsonNode detail = get(8, "items/event/4");
        JsonNode questions = detail.required("questions");
        assertThat(questions.get(0).required("id").intValue()).isEqualTo(30);
        assertThat(questions.get(1).required("id").intValue()).isEqualTo(21);
        JsonNode source = detail.required("sources").findParents("conversationId").stream()
            .filter(ref -> ref.required("id").intValue() == 4838).findFirst().orElseThrow();
        assertThat(source.required("conversationId").intValue()).isOne();
        assertThat(source.required("conversationName").textValue()).isNotBlank();
        assertThat(source.required("senderName").textValue()).isNotBlank();
        OffsetDateTime sent = OffsetDateTime.parse(source.required("sentAt").textValue());
        for (int i = 0; i < 2; i++) {
            JsonNode question = questions.get(i);
            assertThat(question.required("sourceMessageIds").get(0).intValue()).isEqualTo(4838);
            assertThat(question.required("askedBy").required("name")).isNotEqualTo(source.get("senderName"));
            assertThat(OffsetDateTime.parse(question.required("askedAt").textValue())).isAfter(sent);
        }
        assertThat(questions.get(0).required("replies").size()).isZero();
        assertThat(questions.get(1).required("replies").get(0).required("messageId").intValue()).isEqualTo(4838);
        assertThat(questions.get(2).required("sourceMessageIds").size()).isEqualTo(2);
    }

    @Test
    void allSevenCardsParseWithAndWithoutPrimaryConversation() {
        JsonNode cards = get(2, "events/overviews?eventIds=17,18,9,13,8,5,2");
        assertThat(cards.findValuesAsText("eventId")).containsExactly("17", "18", "9", "13", "8", "5", "2");
        for (JsonNode card : cards) {
            int id = card.required("eventId").intValue();
            OffsetDateTime.parse(card.required("updatedAt").textValue());
            JsonNode detail = get(2, "items/event/" + id);
            assertThat(detail.required("updatedAt")).isEqualTo(card.get("updatedAt"));
            assertThat(detail.required("questions").size()).isEqualTo(card.required("questionCount").intValue());
            assertThat(detail.required("tasks").size()).isEqualTo(card.required("taskCount").intValue());
            for (String field : List.of("code", "title", "ownerName", "progressSummary", "nextStep")) {
                assertThat(card.required(field).isTextual()).as(field).isTrue();
            }
            for (String field : List.of("questionCount", "replyCount", "taskCount", "completedTaskCount")) {
                assertThat(card.required(field).isIntegralNumber()).as(field).isTrue();
                assertThat(card.get(field).intValue()).isNotNegative();
            }
            assertThat(card.required("awaitingReply").isArray()).isTrue();
            if (id == 18 || id == 8) {
                assertThat(card.has("conversationName")).as("event %d", id).isFalse();
            } else {
                assertThat(card.required("conversationName").textValue()).isNotBlank();
            }
        }
    }
}
