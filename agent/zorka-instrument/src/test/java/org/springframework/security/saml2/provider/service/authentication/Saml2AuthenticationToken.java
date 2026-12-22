package org.springframework.security.saml2.provider.service.authentication;

import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Fake token class (mechanism table row). */
public class Saml2AuthenticationToken extends AbstractAuthenticationToken {

    public Saml2AuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
