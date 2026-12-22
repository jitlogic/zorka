package org.springframework.security.kerberos.authentication;

import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Fake token class (mechanism table row). */
public class KerberosServiceRequestToken extends AbstractAuthenticationToken {

    public KerberosServiceRequestToken(Object principal, Object credentials, boolean authenticated) {
        super(principal, credentials, authenticated);
    }
}
