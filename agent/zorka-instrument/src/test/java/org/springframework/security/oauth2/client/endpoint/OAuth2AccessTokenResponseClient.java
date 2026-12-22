package org.springframework.security.oauth2.client.endpoint;

/** Fake of the client of an OAuth 2.0 token endpoint: a typed implementation gets a bridge method. */
public interface OAuth2AccessTokenResponseClient<T extends AbstractOAuth2AuthorizationGrantRequest> {

    Object getTokenResponse(T authorizationGrantRequest);
}
