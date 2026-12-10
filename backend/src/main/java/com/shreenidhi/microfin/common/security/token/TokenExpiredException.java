package com.shreenidhi.microfin.common.security.token;

import com.shreenidhi.microfin.common.error.UnauthenticatedException;

/** Thrown when a validly signed JWT access token is past its expiry plus leeway (401 {@code TOKEN_EXPIRED}). */
public class TokenExpiredException extends UnauthenticatedException {

    public TokenExpiredException(String detail) {
        super("TOKEN_EXPIRED", detail);
    }
}
