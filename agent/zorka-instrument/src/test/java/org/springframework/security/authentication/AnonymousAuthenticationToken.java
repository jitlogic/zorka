package org.springframework.security.authentication;

/** Fake token class (mechanism table row). */
public class AnonymousAuthenticationToken extends AbstractAuthenticationToken {

    public AnonymousAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
