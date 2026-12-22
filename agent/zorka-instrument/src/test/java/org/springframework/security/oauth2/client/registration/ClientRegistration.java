package org.springframework.security.oauth2.client.registration;

/** Fake of a client registration: the token endpoint and the client secret. */
public final class ClientRegistration {

    private final String clientSecret;
    private final ProviderDetails providerDetails;

    public ClientRegistration(String tokenUri, String clientSecret) {
        this.clientSecret = clientSecret;
        this.providerDetails = new ProviderDetails(tokenUri);
    }

    public String getClientSecret() {
        return clientSecret;
    }

    public ProviderDetails getProviderDetails() {
        return providerDetails;
    }

    /** Endpoints of the provider. */
    public static final class ProviderDetails {

        private final String tokenUri;

        ProviderDetails(String tokenUri) {
            this.tokenUri = tokenUri;
        }

        public String getTokenUri() {
            return tokenUri;
        }
    }
}
