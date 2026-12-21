package org.springframework.security.authentication;

import org.springframework.security.core.AuthenticationException;

/** Fake of the failure of a wrong password. */
public class BadCredentialsException extends AuthenticationException {

    public BadCredentialsException(String msg) {
        super(msg);
    }
}
