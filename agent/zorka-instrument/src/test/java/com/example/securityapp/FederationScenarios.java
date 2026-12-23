package com.example.securityapp;

import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.example.http.TestServlet;
import com.example.http.Wire;
import com.example.http.WireClient;
import org.apereo.cas.client.validation.AbstractUrlBasedTicketValidator;
import org.apereo.cas.client.validation.InvalidProxyChainTicketValidationException;
import org.apereo.cas.client.validation.TicketValidationException;
import org.apereo.cas.client.validation.TicketValidator;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.kerberos.authentication.KerberosTicketValidator;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2ClientCredentialsGrantRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.saml2.core.Saml2Error;
import org.springframework.security.saml2.provider.service.authentication.Saml2AuthenticationException;
import org.springframework.security.web.webauthn.management.RelyingPartyRegistrationRequest;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Federated authentication through the fakes: OAuth2 login, Authorization Server grants, SAML2, CAS, Kerberos and
 * WebAuthn. Entry points, results and flags as in {@link SecurityScenarios}.
 */
public final class FederationScenarios {

    private FederationScenarios() {
    }

    static RuntimeException failure(String kind, String code, String message) {
        if ("oauth2".equals(kind)) {
            return new OAuth2AuthenticationException(new OAuth2Error(code), message);
        } else if ("authorizationRequest".equals(kind)) {
            return new OAuth2AuthorizationCodeRequestAuthenticationException(new OAuth2Error(code), message);
        } else if ("noError".equals(kind)) {
            return new OAuth2AuthenticationException(null, message);
        } else if ("bearer".equals(kind)) {
            return new InvalidBearerTokenException(message);
        } else if ("saml2".equals(kind)) {
            return new Saml2AuthenticationException(new Saml2Error(code), message);
        }
        return null;
    }

    /**
     * One authentication with a request token of the given class.
     *
     * @param tokenClass class name of the request token (principal and credentials: {@code secret})
     * @param failure    null for a success, else the exception: {@code oauth2}, {@code authorizationRequest},
     *                   {@code noError} (an OAuth2 failure without its error), {@code bearer} or {@code saml2}
     * @param code       protocol error code of the failure
     */
    public static Map<String, Object> authenticate(String tokenClass, String failure, String code, String secret,
                                                   String flags) {
        final Authentication request;
        try {
            request = (Authentication) Class.forName(tokenClass).getConstructor(Object.class, Object.class,
                boolean.class).newInstance(secret, secret, false);
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException(tokenClass, e);
        }
        final RuntimeException thrown = failure(failure, code, secret);
        final ProviderManager manager = new ProviderManager(authentication -> {
            if (thrown != null) {
                throw thrown;
            }
            return authentication;
        }, null);
        return SecurityScenarios.run(SecurityScenarios.flags(flags), thrown, request,
            () -> manager.authenticate(request));
    }

    // ---------------------------------------------------------------- OAuth2 token client

    /** The token response client of the application: javac emits a bridge {@code getTokenResponse}. */
    public static final class TokenClient
        implements OAuth2AccessTokenResponseClient<OAuth2ClientCredentialsGrantRequest> {

        private final Wire wire;
        private final RuntimeException failure;
        final Object response = new Object();

        TokenClient(Wire wire, RuntimeException failure) {
            this.wire = wire;
            this.failure = failure;
        }

        @Override
        public Object getTokenResponse(OAuth2ClientCredentialsGrantRequest request) {
            if (wire != null) {
                wire.send(new HashMap<String, String>(),
                    request.getClientRegistration().getProviderDetails().getTokenUri());
            }
            if (failure != null) {
                throw failure;
            }
            return response;
        }
    }

    /**
     * One token request over the wire client, called through the interface (so through the bridge).
     *
     * @param status  status of the response; 0: the client's HTTP client is not observed (no wire call)
     * @param failure {@code null} or a kind of {@link #authenticate}, thrown after the wire call
     * @param secret  client secret, also the message of the failure
     */
    public static Map<String, Object> tokenRequest(String tokenUri, int status, String failure, String code,
                                                   String secret, String flags) {
        final RuntimeException thrown = failure(failure, code, secret);
        final TokenClient client = new TokenClient(status != 0 ? new WireClient(new int[] {status}) : null, thrown);
        final OAuth2AccessTokenResponseClient<OAuth2ClientCredentialsGrantRequest> api = client;
        final OAuth2ClientCredentialsGrantRequest request =
            new OAuth2ClientCredentialsGrantRequest(new ClientRegistration(tokenUri, secret));
        return SecurityScenarios.run(SecurityScenarios.flags(flags), thrown, client.response,
            () -> api.getTokenResponse(request));
    }

    // ---------------------------------------------------------------- CAS

    /** A validator that asks the CAS server over the wire client. */
    public static final class ServiceTicketValidator extends AbstractUrlBasedTicketValidator {

        private final Wire wire;
        private final Exception failure;
        private final Object assertion;

        ServiceTicketValidator(String prefix, Wire wire, Exception failure, Object assertion) {
            super(prefix);
            this.wire = wire;
            this.failure = failure;
            this.assertion = assertion;
        }

        @Override
        protected String getUrlSuffix() {
            return "p3/serviceValidate";
        }

        /** Public, unlike the CAS client's: the tracer takes public methods, so it is a frame below validate. */
        @Override
        public Object retrieveResponseFromServer(String validationUrl, String ticket)
            throws TicketValidationException {
            wire.send(new HashMap<String, String>(), validationUrl);
            return answer(failure, assertion);
        }
    }

    /** As {@code CasJWTTicketValidator}: checks the ticket itself, with no HTTP call and no server URL. */
    public static final class JwtTicketValidator implements TicketValidator {

        private final Exception failure;
        private final Object assertion;

        JwtTicketValidator(Exception failure, Object assertion) {
            this.failure = failure;
            this.assertion = assertion;
        }

        @Override
        public Object validate(String ticket, String service) throws TicketValidationException {
            return answer(failure, assertion);
        }
    }

    static Object answer(Exception failure, Object result) throws TicketValidationException {
        if (failure instanceof TicketValidationException) {
            throw (TicketValidationException) failure;
        } else if (failure != null) {
            throw (RuntimeException) failure;
        }
        return result;
    }

    static final String SERVICE = "http://localhost/fed/cas";

    /**
     * The failures of the CAS client, each with the ticket in a message: its own ones and, as
     * {@code CommonUtils.getResponseFromServer} on an HTTP error of the server, a {@code RuntimeException} whose
     * cause holds the whole URL.
     */
    private static Exception casFailure(String failure, String ticket) {
        final String message = "Ticket '" + ticket + "' not recognized";
        return failure == null ? null
            : "refused".equals(failure) ? new TicketValidationException(message)
            : "proxy".equals(failure) ? new InvalidProxyChainTicketValidationException(message)
            : "http".equals(failure) ? new RuntimeException(new IOException("Server returned HTTP response code: 500"
                + " for URL: http://cas.test/cas/p3/serviceValidate?ticket=" + ticket))
            : new IllegalStateException(message);
    }

    private static TicketValidator casValidator(String prefix, Exception failure, Object assertion) {
        return prefix == null ? new JwtTicketValidator(failure, assertion)
            : new ServiceTicketValidator(prefix, new WireClient(new int[] {200}), failure, assertion);
    }

    /**
     * One CAS ticket validation.
     *
     * @param prefix  CAS server URL prefix, or null for the validator without an HTTP call
     * @param failure null, {@code refused}, {@code proxy} (both CAS's), {@code http} (see {@code casFailure}) or
     *                anything else for an {@code IllegalStateException}; their messages have the ticket
     */
    public static Map<String, Object> casValidate(String prefix, String failure, String ticket, String flags) {
        final Exception thrown = casFailure(failure, ticket);
        final Object assertion = new Object();
        final TicketValidator validator = casValidator(prefix, thrown, assertion);
        return SecurityScenarios.run(SecurityScenarios.flags(flags), thrown, assertion,
            () -> validator.validate(ticket, SERVICE));
    }

    /**
     * One failed CAS ticket validation inside a servlet request.
     *
     * @param out what leaves {@code TestServlet#service}: {@code itself} (a checked failure in a
     *            {@code RuntimeException}), {@code wrapped} (as {@code CasAuthenticationProvider} does:
     *            with the failure's message) or {@code unrelated} (another exception, without the failure)
     * @return class name of what left the servlet
     */
    public static String casServlet(String prefix, String failure, String ticket, String out) {
        final TicketValidator validator = casValidator(prefix, casFailure(failure, ticket), new Object());
        final TestServlet servlet = new TestServlet(() -> {
            try {
                validator.validate(ticket, SERVICE);
            } catch (TicketValidationException | RuntimeException e) {
                if ("unrelated".equals(out)) {
                    throw new IllegalStateException("unrelated failure");
                }
                if ("wrapped".equals(out)) {
                    throw new IllegalStateException(e.getMessage(), e);
                }
                throw e instanceof RuntimeException ? (RuntimeException) e : new RuntimeException(e);
            }
        });
        try {
            servlet.service(new TestRequest("GET", "/fed/cas"), new TestResponse(200));
            return null;
        } catch (RuntimeException e) {
            return e.getClass().getName();
        }
    }

    // ---------------------------------------------------------------- Kerberos, WebAuthn

    static RuntimeException unchecked(String failure, String message) {
        return failure == null ? null : "bad".equals(failure) ? new BadCredentialsException(message)
            : new IllegalStateException(message);
    }

    /** As {@code SunJaasKerberosTicketValidator}. */
    public static final class TicketChecker implements KerberosTicketValidator {

        private final RuntimeException failure;
        final Object validation = new Object();

        TicketChecker(RuntimeException failure) {
            this.failure = failure;
        }

        @Override
        public Object validateTicket(byte[] token) {
            if (failure != null) {
                throw failure;
            }
            return validation;
        }
    }

    /**
     * One Kerberos ticket validation.
     *
     * @param failure null, {@code bad} ({@code BadCredentialsException}) or anything else for an
     *                {@code IllegalStateException}
     */
    public static Map<String, Object> kerberosValidate(String failure, String ticket, String flags) {
        final RuntimeException thrown = unchecked(failure, ticket);
        final TicketChecker validator = new TicketChecker(thrown);
        return SecurityScenarios.run(SecurityScenarios.flags(flags), thrown, validator.validation,
            () -> validator.validateTicket(ticket.getBytes("UTF-8")));
    }

    /** As {@code Webauthn4JRelyingPartyOperations}; with a delegate, a decorator of the application. */
    public static final class RelyingParty implements WebAuthnRelyingPartyOperations {

        private final RuntimeException failure;
        private final RelyingParty delegate;
        final Object credential;

        RelyingParty(RuntimeException failure, RelyingParty delegate) {
            this.failure = failure;
            this.delegate = delegate;
            this.credential = delegate != null ? delegate.credential : new Object();
        }

        @Override
        public Object registerCredential(RelyingPartyRegistrationRequest request) {
            if (delegate != null) {
                return delegate.registerCredential(request);
            }
            if (failure != null) {
                throw failure;
            }
            return credential;
        }
    }

    /** One WebAuthn credential registration; {@code failure} as for {@link #kerberosValidate}. */
    public static Map<String, Object> webauthnRegister(String failure, String secret, String flags) {
        final RuntimeException thrown = unchecked(failure, secret);
        final RelyingParty party = new RelyingParty(null, new RelyingParty(thrown, null));
        return SecurityScenarios.run(SecurityScenarios.flags(flags), thrown, party.credential,
            () -> party.registerCredential(new RelyingPartyRegistrationRequest() { }));
    }
}
