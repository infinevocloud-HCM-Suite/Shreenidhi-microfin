package com.shreenidhi.microfin.common.security.token;

import java.time.OffsetDateTime;

/** Signed access token and its IST expiration timestamp. */
public record IssuedToken(String token, OffsetDateTime expiresAt) {
}
