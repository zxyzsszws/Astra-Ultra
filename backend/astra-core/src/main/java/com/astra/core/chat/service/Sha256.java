package com.astra.core.chat.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** SHA-256 十六进制摘要（幂等指纹用）。 */
final class Sha256 {
  private static final char[] HEX = "0123456789abcdef".toCharArray();

  private Sha256() {}

  static String hex(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
      char[] out = new char[bytes.length * 2];
      for (int i = 0; i < bytes.length; i++) {
        int b = bytes[i] & 0xff;
        out[i * 2] = HEX[b >>> 4];
        out[i * 2 + 1] = HEX[b & 0xf];
      }
      return new String(out);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 不可用", ex);
    }
  }
}
