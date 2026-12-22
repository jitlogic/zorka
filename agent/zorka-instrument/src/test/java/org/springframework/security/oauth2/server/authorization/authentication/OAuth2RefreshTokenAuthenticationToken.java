package org.springframework.security.oauth2.server.authorization.authentication;

/** Fake grant token class (mechanism table row). */
public class OAuth2RefreshTokenAuthenticationToken extends OAuth2AuthorizationGrantAuthenticationToken {

    public OAuth2RefreshTokenAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super("refresh_token", principal, credentials, authenticated);
    }
}
