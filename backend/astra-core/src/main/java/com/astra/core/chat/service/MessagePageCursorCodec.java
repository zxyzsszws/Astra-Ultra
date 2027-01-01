package com.astra.core.chat.service;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.core.config.JwtProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 稳定消息分页游标编解码（#54）。游标不透明：base64url(JSON payload) + "." + base64url(HMAC-SHA256)。
 * 签名密钥由 astra.jwt.secret 经固定上下文域分离派生；游标绑定排序版本、actor、会话、时间窗、
 * 快照上界与锚点 (sentAt,id)，任何篡改或跨用户/会话/窗口复用均按 400 拒绝。
 */
class MessagePageCursorCodec {  static final int SORT_VERSION = 1;
  private static final String HMAC_CONTEXT = "astra.message-page-cursor.v1:";
  private static final int MAX_CURSOR_LENGTH = 4096;

  private final ObjectMapper json;
  private final byte[] key;

  MessagePageCursorCodec(JwtProperties properties, ObjectMapper json) {
    this.json = json;
    this.key = (HMAC_CONTEXT + properties.secret()).getBytes(StandardCharsets.UTF_8);
  }

  record Payload(int v, long actorId, long conversationId, String from, String to, long upperBound,
                 String anchorSentAt, long anchorId) {}

  String encode(Payload payload) {
    try {
      byte[] data = json.writeValueAsBytes(payload);
      String body = Base64.getUrlEncoder().withoutPadding().encodeToString(data);
      String signature = Base64.getUrlEncoder().withoutPadding()
          .encodeToString(sign(body.getBytes(StandardCharsets.US_ASCII)));
      return body + "." + signature;
    } catch (java.io.IOException ex) {
      throw new IllegalStateException("无法编码消息分页游标", ex);
    }
  }

  Payload decode(String cursor) {
    if (cursor == null || cursor.length() > MAX_CURSOR_LENGTH) {
      throw invalid();
    }
    int dot = cursor.indexOf('.');
    if (dot <= 0 || dot != cursor.lastIndexOf('.') || dot == cursor.length() - 1) {
      throw invalid();
    }
    String body = cursor.substring(0, dot);
    String signature = cursor.substring(dot + 1);
    try {
      byte[] provided = Base64.getUrlDecoder().decode(signature);
      byte[] expected = sign(body.getBytes(StandardCharsets.US_ASCII));
      if (!MessageDigest.isEqual(provided, expected)) {
        throw invalid();
      }
      byte[] data = Base64.getUrlDecoder().decode(body);
      Payload payload = json.readValue(data, Payload.class);
      validate(payload);
      return payload;
    } catch (BusinessException ex) {
      throw ex;
    } catch (Exception ex) {
      throw invalid();
    }
  }

  private void validate(Payload payload) {
    if (payload == null || payload.v() != SORT_VERSION || payload.actorId() <= 0
        || payload.conversationId() <= 0 || payload.upperBound() <= 0 || payload.anchorId() <= 0
        || payload.anchorId() > payload.upperBound() || payload.anchorSentAt() == null) {
      throw invalid();
    }
    try {
      LocalDateTime anchor = LocalDateTime.parse(payload.anchorSentAt());
      if (payload.from() != null) {
        LocalDateTime from = LocalDateTime.parse(payload.from());
        if (anchor.isBefore(from)) {
          throw invalid();
        }
      }
      if (payload.to() != null) {
        LocalDateTime to = LocalDateTime.parse(payload.to());
        if (!anchor.isBefore(to)) {
          throw invalid();
        }
        if (payload.from() != null && !LocalDateTime.parse(payload.from()).isBefore(to)) {
          throw invalid();
        }
      }
    } catch (DateTimeParseException ex) {
      throw invalid();
    }
  }

  private byte[] sign(byte[] data) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key, "HmacSHA256"));
      return mac.doFinal(data);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("无法计算消息分页游标签名", ex);
    }
  }

  private BusinessException invalid() {
    return new BusinessException(ErrorCode.BAD_REQUEST, "分页游标无效");
  }
}
