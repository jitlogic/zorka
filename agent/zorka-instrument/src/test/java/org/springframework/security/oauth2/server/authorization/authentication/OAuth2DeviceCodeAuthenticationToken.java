package org.springframework.security.oauth2.server.authorization.authentication;

/** Fake grant token class (mechanism table row). */
public class OAuth2DeviceCodeAuthenticationToken extends OAuth2AuthorizationGrantAuthenticationToken {

    public OAuth2DeviceCodeAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super("urn:ietf:params:oauth:grant-type:device_code", principal, credentials, authenticated);
    }
}
