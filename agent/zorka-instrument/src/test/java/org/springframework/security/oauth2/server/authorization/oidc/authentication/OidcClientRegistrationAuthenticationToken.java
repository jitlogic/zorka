package org.springframework.security.oauth2.server.authorization.oidc.authentication;

import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Fake token class (mechanism table row). */
public class OidcClientRegistrationAuthenticationToken extends AbstractAuthenticationToken {

    public OidcClientRegistrationAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
