package org.springframework.security.authentication.ott;

import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Fake token class (mechanism table row). */
public class OneTimeTokenAuthenticationToken extends AbstractAuthenticationToken {

    public OneTimeTokenAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
