package org.springframework.security.authentication;

/** Fake token class (mechanism table row). */
public class RememberMeAuthenticationToken extends AbstractAuthenticationToken {

    public RememberMeAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
