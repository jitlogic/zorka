package org.springframework.security.oauth2.jwt;

/** Fake of Spring Security's JWT decoder. */
public interface JwtDecoder {

    Object decode(String token) throws JwtException;
}
