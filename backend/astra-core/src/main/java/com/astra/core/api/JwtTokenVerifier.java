package com.astra.core.api;

/** Verify a JWT and return its user ID. Invalid or expired tokens raise a business error. */
public interface JwtTokenVerifier {
  long verify(String token);
}
