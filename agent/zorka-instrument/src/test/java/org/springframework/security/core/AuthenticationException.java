package org.springframework.security.core;

/** Fake of Spring Security's base of authentication failures. */
public abstract class AuthenticationException extends RuntimeException {

    protected AuthenticationException(String msg) {
        super(msg);
    }
}
