package com.astra.agent.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * AES-256-GCM for agent_model_config.api_key_encrypted.
 * The configured secret may be a Base64-encoded 32-byte key; otherwise it is stretched with
 * SHA-256 so existing dev placeholder configuration keeps working. Plaintext is never logged.
 */
@Component
public class ModelConfigCipher {
  private static final String PREFIX = "v1:";
  private static final int IV_BYTES = 12;
  private static final int TAG_BITS = 128;

  private final SecretKeySpec key;
  private final SecureRandom random = new SecureRandom();

  public ModelConfigCipher(@Value("${astra.llm.key-secret:}") String secret) {
    if (secret == null || secret.isBlank()) {
      throw new IllegalStateException("astra.llm.key-secret is not configured");
    }
    this.key = new SecretKeySpec(deriveKey(secret), "AES");
  }

  private static byte[] deriveKey(String secret) {
    try {
      byte[] decoded = Base64.getDecoder().decode(secret);
      if (decoded.length == 32) {
        return decoded;
      }
    } catch (IllegalArgumentException ignored) {
      // Not Base64; fall through to SHA-256 derivation.
    }
    try {
      return MessageDigest.getInstance("SHA-256")
          .digest(secret.getBytes(StandardCharsets.UTF_8));
    } catch (Exception ex) {
      throw new IllegalStateException("Unable to derive encryption key");
    }
  }

  public String encrypt(String plaintext) {
    if (plaintext == null || plaintext.isEmpty()) {
      throw new IllegalArgumentException("apiKey is required");
    }
    try {
      byte[] iv = new byte[IV_BYTES];
      random.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
      byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
      byte[] combined = new byte[iv.length + encrypted.length];
      System.arraycopy(iv, 0, combined, 0, iv.length);
      System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
      return PREFIX + Base64.getEncoder().encodeToString(combined);
    } catch (Exception ex) {
      throw new IllegalStateException("Unable to encrypt model api key");
    }
  }

  public String decrypt(String stored) {
    if (stored == null || !stored.startsWith(PREFIX)) {
      throw new IllegalArgumentException("Unsupported ciphertext");
    }
    try {
      byte[] combined = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
      if (combined.length <= IV_BYTES) {
        throw new IllegalArgumentException("Invalid ciphertext");
      }
      byte[] iv = new byte[IV_BYTES];
      System.arraycopy(combined, 0, iv, 0, IV_BYTES);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
      byte[] plain = cipher.doFinal(combined, IV_BYTES, combined.length - IV_BYTES);
      return new String(plain, StandardCharsets.UTF_8);
    } catch (Exception ex) {
      throw new IllegalArgumentException("Unable to decrypt model api key");
    }
  }

  /** Mask like {@code sk-****abcd}; never reveals a usable key. */
  public static String mask(String plaintext) {
    if (plaintext == null || plaintext.isEmpty()) {
      return "";
    }
    if (plaintext.length() <= 4) {
      return "****";
    }
    String suffix = plaintext.substring(plaintext.length() - 4);
    String prefix = plaintext.startsWith("sk-") ? "sk-" : plaintext.substring(0, 1);
    return prefix + "****" + suffix;
  }
}
