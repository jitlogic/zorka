package org.springframework.security.authentication;

/** Fake token class (mechanism table row). */
public class UsernamePasswordAuthenticationToken extends AbstractAuthenticationToken {

    public UsernamePasswordAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
