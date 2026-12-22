package org.springframework.security.oauth2.client.endpoint;

import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;

/** Fake of a token request: its grant type and the client registration. */
public abstract class AbstractOAuth2AuthorizationGrantRequest {

    private final AuthorizationGrantType grantType;
    private final ClientRegistration clientRegistration;

    protected AbstractOAuth2AuthorizationGrantRequest(AuthorizationGrantType grantType,
                                                      ClientRegistration clientRegistration) {
        this.grantType = grantType;
        this.clientRegistration = clientRegistration;
    }

    public AuthorizationGrantType getGrantType() {
        return grantType;
    }

    public ClientRegistration getClientRegistration() {
        return clientRegistration;
    }
}
