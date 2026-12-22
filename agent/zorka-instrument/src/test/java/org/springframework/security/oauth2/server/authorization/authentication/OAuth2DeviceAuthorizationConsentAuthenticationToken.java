package org.springframework.security.oauth2.server.authorization.authentication;

import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Fake token class (mechanism table row). */
public class OAuth2DeviceAuthorizationConsentAuthenticationToken extends AbstractAuthenticationToken {

    public OAuth2DeviceAuthorizationConsentAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
