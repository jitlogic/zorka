package org.springframework.security.oauth2.jwt;

/** Fake of the failure of a token that fails validation (expired, wrong issuer). */
public class JwtValidationException extends BadJwtException {

    public JwtValidationException(String message) {
        super(message);
    }
}
