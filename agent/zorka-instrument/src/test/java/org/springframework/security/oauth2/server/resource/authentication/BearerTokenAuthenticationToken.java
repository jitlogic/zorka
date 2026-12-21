package org.springframework.security.oauth2.server.resource.authentication;

import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Fake token class (mechanism table row). */
public class BearerTokenAuthenticationToken extends AbstractAuthenticationToken {

    public BearerTokenAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
