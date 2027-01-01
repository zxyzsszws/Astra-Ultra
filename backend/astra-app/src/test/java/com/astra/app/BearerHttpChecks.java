package com.astra.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** HTTP checks against the running production chain and an isolated, seeded MySQL database. */
final class BearerHttpChecks {
  static final String ALLOWED_ORIGIN = "http://localhost:5173";
  private static final String ME = "/api/auth/me";
  private static final String CONVERSATIONS = "/api/conversations";
  private static final String CHAT_STREAM = "/api/chat/stream";
  private static final String SAMPLE_PASSWORD = "Astra@2026";

  private final URI base;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final ObjectMapper json = new ObjectMapper();

  BearerHttpChecks(int port) {
    base = URI.create("http://127.0.0.1:" + port);
  }

  void verify(Connection database, String jwtSecret) throws Exception {
    String user = login("U008");
    String admin = login("SA01");
    assertThat(get(ME, user).path("data").path("account").asText()).isEqualTo("U008");
    assertThat(get(CONVERSATIONS, user).path("data").path("items").isArray()).isTrue();

    verifyCandidates(admin);

    error(send(request(ME)), 401, "UNAUTHORIZED");
    error(send(request(ME).header("Authorization", "Bearer not-a-jwt")), 401, "UNAUTHORIZED");
    error(send(request(ME).header("Authorization", "Bearer " + tamperSignature(user))),
        401, "UNAUTHORIZED");
    error(send(request(ME).header("Authorization", "Bearer " + expiredToken(jwtSecret))),
        401, "TOKEN_EXPIRED");
    error(send(request(ME).header("Authorization", "Basic unused")), 401, "UNAUTHORIZED");
    error(send(request(ME).header("Authorization", "Bearer " + user)
        .header("Authorization", "Bearer not-a-jwt")), 401, "UNAUTHORIZED");

    error(send(loginRequest("U019", SAMPLE_PASSWORD)), 401, "AUTH_ACCOUNT_DISABLED");
    error(send(loginRequest("U019", "wrong-password")), 401, "UNAUTHORIZED");
    error(send(loginRequest("unknown-test-account", "wrong-password")), 401, "UNAUTHORIZED");
    error(send(request(CONVERSATIONS).header("Authorization", "Bearer " + admin)), 403, "FORBIDDEN");
    error(send(request("/api/admin/users").header("Authorization", "Bearer " + user)), 403, "FORBIDDEN");
    rejectStream(null, 401, "UNAUTHORIZED");
    rejectStream("not-a-jwt", 401, "UNAUTHORIZED");
    rejectStream(admin, 403, "FORBIDDEN");
    acceptStream(user);

    try {
      changeUser(database, "ADMIN", "ACTIVE");
      assertThat(get(ME, user).path("data").path("role").asText()).isEqualTo("ADMIN");
      error(send(request(CONVERSATIONS).header("Authorization", "Bearer " + user)), 403, "FORBIDDEN");
      rejectStream(user, 403, "FORBIDDEN");
      changeUser(database, "OPS", "DISABLED");
      error(send(request(ME).header("Authorization", "Bearer " + user)), 401, "AUTH_ACCOUNT_DISABLED");
      error(send(request(CONVERSATIONS).header("Authorization", "Bearer " + user)),
          401, "AUTH_ACCOUNT_DISABLED");
    } finally {
      changeUser(database, "OPS", "ACTIVE");
    }
    get(CONVERSATIONS, user);
    verifyCors(user);
  }

  private void verifyCandidates(String admin) throws Exception {
    String path = "/api/messages/candidates?conversationId=5&pageSize=1";
    error(send(request(path)), 401, "UNAUTHORIZED");
    error(send(request(path).header("Authorization", "Bearer " + admin)), 403, "FORBIDDEN");
    String reader = login("U002");
    JsonNode page = get(path, reader).path("data");
    assertThat(page.path("total").asInt()).isPositive();
    assertThat(page.path("items").size()).isEqualTo(1);
    JsonNode item = page.path("items").get(0);
    assertThat(item.path("type").asText()).isEqualTo("MESSAGE");
    assertThat(item.path("conversationId").asLong()).isEqualTo(5);
    for (String field : new String[] {"code", "label", "senderName", "sentAt", "conversationName"}) {
      assertThat(item.path(field).asText()).as(field).isNotBlank();
    }
    JsonNode context = get("/api/messages/" + item.path("id").asLong(), reader).path("data");
    assertThat(context.path("conversation").path("id").asLong()).isEqualTo(5);
    assertThat(context.path("conversation").path("canSend").asBoolean()).isTrue();
  }

  private void verifyCors(String token) throws Exception {
    var allowed = send(preflight(ALLOWED_ORIGIN));
    assertThat(allowed.statusCode()).isEqualTo(200);
    assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin")).contains(ALLOWED_ORIGIN);
    assertThat(allowed.headers().firstValue("Access-Control-Allow-Headers").orElse(""))
        .containsIgnoringCase("Authorization").containsIgnoringCase("Last-Event-ID");
    assertThat(allowed.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
    var denied = send(preflight("https://unlisted.invalid"));
    assertThat(denied.statusCode()).isEqualTo(403);
    assertThat(denied.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    var actual = send(request(ME).header("Origin", ALLOWED_ORIGIN)
        .header("Authorization", "Bearer " + token));
    assertThat(actual.statusCode()).isEqualTo(200);
    assertThat(actual.headers().firstValue("Access-Control-Expose-Headers").orElse(""))
        .containsIgnoringCase("X-Request-Id");
  }

  private HttpRequest.Builder preflight(String origin) {
    return request(CHAT_STREAM).header("Origin", origin)
        .header("Access-Control-Request-Method", "GET")
        .header("Access-Control-Request-Headers", "Authorization, Last-Event-ID")
        .method("OPTIONS", HttpRequest.BodyPublishers.noBody());
  }

  private void rejectStream(String token, int status, String code) throws Exception {
    var request = request(CHAT_STREAM).header("Accept", "text/event-stream");
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    var response = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
    try (var body = response.body()) {
      assertThat(response.statusCode()).isEqualTo(status);
      assertThat(response.headers().firstValue("Content-Type").orElse(""))
          .startsWith("application/json");
      assertError(json.readTree(body), response, code);
    }
  }

  private void acceptStream(String token) throws Exception {
    var request = request(CHAT_STREAM).header("Accept", "text/event-stream")
        .header("Authorization", "Bearer " + token);
    var response = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
    try (var body = response.body()) {
      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(response.headers().firstValue("Content-Type").orElse(""))
          .startsWith("text/event-stream");
      assertThat(response.headers().firstValue("X-Request-Id")).isPresent();
    }
  }

  private HttpRequest.Builder loginRequest(String account, String password) throws Exception {
    return request("/api/auth/login").header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
            Map.of("account", account, "password", password))));
  }

  private String login(String account) throws Exception {
    var response = send(loginRequest(account, SAMPLE_PASSWORD));
    assertThat(response.statusCode()).isEqualTo(200);
    String token = json.readTree(response.body()).path("data").path("token").asText();
    assertThat(token.isBlank()).isFalse();
    return token;
  }

  private JsonNode get(String path, String token) throws Exception {
    var response = send(request(path).header("Authorization", "Bearer " + token));
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
    return json.readTree(response.body());
  }

  private void error(HttpResponse<String> response, int status, String code) throws Exception {
    assertThat(response.statusCode()).isEqualTo(status);
    assertError(json.readTree(response.body()), response, code);
  }

  private void assertError(JsonNode error, HttpResponse<?> response, String code) {
    assertThat(error.path("code").asText()).isEqualTo(code);
    assertThat(error.path("message").asText()).isNotBlank();
    assertThat(error.path("requestId").asText()).startsWith("req_")
        .isEqualTo(response.headers().firstValue("X-Request-Id").orElse(""));
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(10));
  }

  private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static void changeUser(Connection database, String role, String status) throws Exception {
    try (var update = database.prepareStatement("UPDATE iam_user SET role=?, status=? WHERE id=8")) {
      update.setString(1, role);
      update.setString(2, status);
      assertThat(update.executeUpdate()).isEqualTo(1);
    }
  }

  private static String expiredToken(String secret) {
    var key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    return Jwts.builder().subject("8")
        .expiration(Date.from(Instant.now().minusSeconds(120))).signWith(key).compact();
  }

  private static String tamperSignature(String token) {
    int firstSignatureCharacter = token.lastIndexOf('.') + 1;
    return token.substring(0, firstSignatureCharacter)
        + (token.charAt(firstSignatureCharacter) == 'A' ? 'B' : 'A')
        + token.substring(firstSignatureCharacter + 1);
  }
}
