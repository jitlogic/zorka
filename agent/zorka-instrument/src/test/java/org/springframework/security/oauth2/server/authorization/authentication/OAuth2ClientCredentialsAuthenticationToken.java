package org.springframework.security.oauth2.server.authorization.authentication;

/** Fake grant token class (mechanism table row). */
public class OAuth2ClientCredentialsAuthenticationToken extends OAuth2AuthorizationGrantAuthenticationToken {

    public OAuth2ClientCredentialsAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super("client_credentials", principal, credentials, authenticated);
    }
}
