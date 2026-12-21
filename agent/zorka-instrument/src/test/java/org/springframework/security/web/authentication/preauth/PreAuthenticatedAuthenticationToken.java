package org.springframework.security.web.authentication.preauth;

import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Fake token class (mechanism table row). */
public class PreAuthenticatedAuthenticationToken extends AbstractAuthenticationToken {

    public PreAuthenticatedAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
