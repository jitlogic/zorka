package org.springframework.security.oauth2.jwt;

/** Fake of the failure of a malformed or badly signed token. */
public class BadJwtException extends JwtException {

    public BadJwtException(String message) {
        super(message);
    }
}
