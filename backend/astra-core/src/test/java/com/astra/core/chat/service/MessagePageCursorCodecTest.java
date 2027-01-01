package com.astra.core.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.core.config.JwtProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** 稳定分页游标编解码纯单测：字段往返、签名校验与不安全载荷拒绝（#54）。 */
class MessagePageCursorCodecTest {
  private static final String SECRET = "unit-test-secret-0123456789abcdef";
  private final MessagePageCursorCodec codec =
      new MessagePageCursorCodec(new JwtProperties(SECRET, 60), new ObjectMapper());

  @Test
  void roundTripsBoundFields() {
    var payload = new MessagePageCursorCodec.Payload(MessagePageCursorCodec.SORT_VERSION,
        8L, 4L, "2026-11-01T00:00", "2026-12-01T00:00", 120000L,
        "2026-11-03T11:19:00.123", 803L);
    String cursor = codec.encode(payload);
    assertThat(cursor).doesNotContain(" ");
    assertThat(codec.decode(cursor)).isEqualTo(payload);
  }

  @Test
  void rejectsTamperedPayloadAndSignatureAndForeignSecret() {
    var payload = new MessagePageCursorCodec.Payload(1, 8L, 4L, null, null, 100L,
        "2026-11-03T11:19", 90L);
    String cursor = codec.encode(payload);

    assertThatThrownBy(() -> codec.decode(cursor.substring(0, cursor.length() - 2) + "xx"))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).code()).isEqualTo(ErrorCode.BAD_REQUEST);
    String body = cursor.substring(0, cursor.indexOf('.'));
    String flipped = (body.charAt(0) == 'A' ? 'B' : 'A') + body.substring(1) + cursor.substring(cursor.indexOf('.'));
    assertThatThrownBy(() -> codec.decode(flipped)).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> codec.decode("not-a-cursor")).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> codec.decode(null)).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> codec.decode(cursor + ".extra")).isInstanceOf(BusinessException.class);

    var other = new MessagePageCursorCodec(
        new JwtProperties("another-secret-0123456789abcdef", 60), new ObjectMapper());
    assertThatThrownBy(() -> other.decode(cursor)).isInstanceOf(BusinessException.class);
  }

  @Test
  void rejectsUnsafePayloadsEvenWhenProperlySigned() {
    assertRejected(new MessagePageCursorCodec.Payload(2, 8L, 4L, null, null, 100L,
        "2026-11-03T11:19", 90L));
    assertRejected(new MessagePageCursorCodec.Payload(1, 8L, 4L, null, null, 100L,
        "2026-11-03T11:19", 101L));
    assertRejected(new MessagePageCursorCodec.Payload(1, 8L, 4L, "2026-11-04T00:00", null, 100L,
        "2026-11-03T11:19", 90L));
    assertRejected(new MessagePageCursorCodec.Payload(1, 8L, 4L, null, "2026-11-03T11:19", 100L,
        "2026-11-03T11:19", 90L));
    assertRejected(new MessagePageCursorCodec.Payload(1, 8L, 4L, null, null, 100L,
        "not-a-time", 90L));
    assertRejected(new MessagePageCursorCodec.Payload(1, 8L, 4L, null, null, 0L,
        "2026-11-03T11:19", 0L));
  }

  private void assertRejected(MessagePageCursorCodec.Payload payload) {
    String cursor = codec.encode(payload);
    assertThatThrownBy(() -> codec.decode(cursor)).isInstanceOf(BusinessException.class);
  }
}
