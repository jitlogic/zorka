package org.springframework.security.oauth2.jwt;

/** Fake of the base of JWT failures (key fetch and other decoding faults throw it as it is). */
public class JwtException extends RuntimeException {

    public JwtException(String message) {
        super(message);
    }
}
