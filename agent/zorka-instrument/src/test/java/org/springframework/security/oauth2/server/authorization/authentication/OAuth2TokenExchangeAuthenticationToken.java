package org.springframework.security.oauth2.server.authorization.authentication;

/** Fake grant token class (mechanism table row). */
public class OAuth2TokenExchangeAuthenticationToken extends OAuth2AuthorizationGrantAuthenticationToken {

    public OAuth2TokenExchangeAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super("urn:ietf:params:oauth:grant-type:token-exchange", principal, credentials, authenticated);
    }
}
