package org.springframework.security.oauth2.server.authorization.authentication;

/** Fake grant token class (mechanism table row). */
public class OAuth2AuthorizationCodeAuthenticationToken extends OAuth2AuthorizationGrantAuthenticationToken {

    public OAuth2AuthorizationCodeAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super("authorization_code", principal, credentials, authenticated);
    }
}
