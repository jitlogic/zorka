package org.springframework.security.oauth2.client.endpoint;

import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;

/** Fake of a client credentials token request. */
public class OAuth2ClientCredentialsGrantRequest extends AbstractOAuth2AuthorizationGrantRequest {

    public OAuth2ClientCredentialsGrantRequest(ClientRegistration clientRegistration) {
        super(new AuthorizationGrantType("client_credentials"), clientRegistration);
    }
}
