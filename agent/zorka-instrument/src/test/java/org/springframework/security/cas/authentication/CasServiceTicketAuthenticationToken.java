package org.springframework.security.cas.authentication;

import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Fake token class (mechanism table row). */
public class CasServiceTicketAuthenticationToken extends AbstractAuthenticationToken {

    public CasServiceTicketAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
