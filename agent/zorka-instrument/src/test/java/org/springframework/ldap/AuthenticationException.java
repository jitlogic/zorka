package org.springframework.ldap;

/**
 * Test stand-in for Spring LDAP's {@code AuthenticationException} under its real name: the {@code ldap} Probes
 * recognise a failed bind by this class name (walking superclasses), without loading the class.
 */
public class AuthenticationException extends RuntimeException {

    public AuthenticationException(String message) {
        super(message);
    }
}
