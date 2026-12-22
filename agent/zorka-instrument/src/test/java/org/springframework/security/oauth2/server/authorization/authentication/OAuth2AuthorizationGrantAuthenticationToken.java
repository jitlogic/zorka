package org.springframework.security.oauth2.server.authorization.authentication;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.core.AuthorizationGrantType;

/** Fake base of the Authorization Server's grant tokens. */
public class OAuth2AuthorizationGrantAuthenticationToken extends AbstractAuthenticationToken {

    private final AuthorizationGrantType grantType;

    protected OAuth2AuthorizationGrantAuthenticationToken(String grantType, Object principal, Object credentials,
                                                          boolean authenticated) {
        super(principal, credentials, authenticated);
        this.grantType = new AuthorizationGrantType(grantType);
    }

    public AuthorizationGrantType getGrantType() {
        return grantType;
    }
}
