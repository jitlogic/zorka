package org.springframework.security.oauth2.server.authorization.authentication;

import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Fake token class (mechanism table row). */
public class OAuth2PushedAuthorizationRequestAuthenticationToken extends AbstractAuthenticationToken {

    public OAuth2PushedAuthorizationRequestAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
