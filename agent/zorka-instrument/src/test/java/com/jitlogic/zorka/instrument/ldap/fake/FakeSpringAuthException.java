package com.jitlogic.zorka.instrument.ldap.fake;

import org.springframework.ldap.AuthenticationException;

/** A subclass of Spring LDAP's {@code AuthenticationException}: recognised through its superclass name. */
public class FakeSpringAuthException extends AuthenticationException {

    public FakeSpringAuthException(String message) {
        super(message);
    }
}
