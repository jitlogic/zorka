package org.springframework.security.web.webauthn.authentication;

import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Fake token class (mechanism table row). */
public class WebAuthnAuthenticationRequestToken extends AbstractAuthenticationToken {

    public WebAuthnAuthenticationRequestToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
