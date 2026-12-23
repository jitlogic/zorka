/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.security;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What the Modules of Probe Group {@code security} build their Probes from: the group, its metrics, the
 * mechanism table and the Probe chains (authentication, authorization, token validation, token clients). Every Probe has
 * a re-entry guard, so only the outermost call of its kind on a thread records. The token client and the CAS ticket
 * validation are client begin points of {@code http}, whose attributes go to that client Span; the others go to the current
 * Span ({@code tracer.attr}): the request's {@code http} server Span in the filter chain, the innermost open Span
 * for method security, nothing without a Span. Probes read only class names, {@code isGranted()} of an
 * authorization result, the grant type of an Authorization Server grant token, and the class name and protocol error
 * code of a thrown exception: never credentials, tokens, claims, principals or arguments.
 *
 * <p>Record fields: {@code SEC_ARG}, {@code SEC_RET}, {@code SEC_ERR} (fetched), {@code SEC_MECH},
 * {@code SEC_OUTCOME}, {@code SEC_REASON}, {@code SEC_DECISION}, {@code SEC_DENIED}, {@code SEC_TYPE},
 * {@code SEC_GRANT}.</p>
 */
public final class SecurityProbes {

    /** Name of the Probe Group. */
    public static final String GROUP = "security";

    /** Re-entry guards, one per Probe kind. */
    public static final String GUARD_AUTHENTICATION = "security.authentication";
    public static final String GUARD_AUTHORIZATION = "security.authorization";
    public static final String GUARD_TOKEN = "security.token";
    public static final String GUARD_WEBAUTHN = "security.webauthn";

    /** Attributes. */
    public static final String MECHANISM = "security.authentication.mechanism";
    public static final String AUTH_OUTCOME = "security.authentication.outcome";
    public static final String FAILURE_REASON = "security.authentication.failure_reason";
    public static final String DECISION = "security.authorization.decision";
    public static final String TOKEN_TYPE = "security.token.type";
    public static final String TOKEN_OUTCOME = "security.token.outcome";
    public static final String GRANT_TYPE = "security.oauth2.grant_type";
    public static final String REGISTRATION_OUTCOME = "security.webauthn.registration.outcome";

    /** Mechanism of a request token class the table does not know. */
    public static final String OTHER = "other";

    /**
     * Exact class name of the request token → {@code security.authentication.mechanism}. Form login and HTTP Basic
     * both send a {@code UsernamePasswordAuthenticationToken}, so both are {@code password}.
     */
    public static final Map<String, String> MECHANISMS;

    /** Exact class names of the Authorization Server's grant tokens, which have {@code getGrantType()}. */
    private static final Set<String> GRANT_TOKENS;

    static {
        Map<String, String> m = new HashMap<String, String>();
        m.put("org.springframework.security.authentication.UsernamePasswordAuthenticationToken", "password");
        m.put("org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken",
            "bearer");
        // deprecated twin of 6.x
        m.put("org.springframework.security.oauth2.server.resource.BearerTokenAuthenticationToken", "bearer");
        m.put("org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken",
            "pre_authenticated");
        m.put("org.springframework.security.authentication.RememberMeAuthenticationToken", "remember_me");
        m.put("org.springframework.security.authentication.ott.OneTimeTokenAuthenticationToken", "one_time_token");
        m.put("org.springframework.security.authentication.AnonymousAuthenticationToken", "anonymous");
        String client = "org.springframework.security.oauth2.client.authentication.";
        m.put(client + "OAuth2LoginAuthenticationToken", "oauth2_login");
        m.put(client + "OAuth2AuthorizationCodeAuthenticationToken", "oauth2_login");
        String server = "org.springframework.security.oauth2.server.authorization.authentication.";
        m.put(server + "OAuth2ClientAuthenticationToken", "oauth2_client_authentication");
        m.put(server + "OAuth2AuthorizationCodeRequestAuthenticationToken", "oauth2_authorization");
        m.put(server + "OAuth2AuthorizationConsentAuthenticationToken", "oauth2_authorization");
        m.put(server + "OAuth2PushedAuthorizationRequestAuthenticationToken", "oauth2_authorization");
        m.put(server + "OAuth2DeviceAuthorizationRequestAuthenticationToken", "oauth2_device_authorization");
        m.put(server + "OAuth2DeviceVerificationAuthenticationToken", "oauth2_device_authorization");
        m.put(server + "OAuth2DeviceAuthorizationConsentAuthenticationToken", "oauth2_device_authorization");
        m.put(server + "OAuth2TokenIntrospectionAuthenticationToken", "oauth2_introspection");
        m.put(server + "OAuth2TokenRevocationAuthenticationToken", "oauth2_revocation");
        Map<String, String> grants = new HashMap<String, String>();
        grants.put(server + "OAuth2AuthorizationCodeAuthenticationToken", "oauth2_authorization_code");
        grants.put(server + "OAuth2ClientCredentialsAuthenticationToken", "oauth2_client_credentials");
        grants.put(server + "OAuth2RefreshTokenAuthenticationToken", "oauth2_refresh_token");
        grants.put(server + "OAuth2DeviceCodeAuthenticationToken", "oauth2_device_code");
        grants.put(server + "OAuth2TokenExchangeAuthenticationToken", "oauth2_token_exchange");
        m.putAll(grants);
        GRANT_TOKENS = Collections.unmodifiableSet(new HashSet<String>(grants.keySet()));
        String oidc = "org.springframework.security.oauth2.server.authorization.oidc.authentication.";
        m.put(oidc + "OidcUserInfoAuthenticationToken", "oidc");
        m.put(oidc + "OidcClientRegistrationAuthenticationToken", "oidc");
        m.put(oidc + "OidcLogoutAuthenticationToken", "oidc");
        m.put("org.springframework.security.saml2.provider.service.authentication.Saml2AuthenticationToken", "saml2");
        m.put("org.springframework.security.cas.authentication.CasServiceTicketAuthenticationToken", "cas");
        m.put("org.springframework.security.kerberos.authentication.KerberosServiceRequestToken", "kerberos");
        m.put("org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationRequestToken",
            "webauthn");
        MECHANISMS = Collections.unmodifiableMap(m);
    }

    /** Exceptions with an OAuth 2.0 error ({@code getError()}); other subclasses keep their class name. */
    private static final Set<String> OAUTH2_EXCEPTIONS = set(
        "org.springframework.security.oauth2.core.OAuth2AuthenticationException",
        "org.springframework.security.oauth2.server.authorization.authentication"
            + ".OAuth2AuthorizationCodeRequestAuthenticationException");

    /** Exception with a SAML 2.0 error ({@code getSaml2Error()}). */
    private static final String SAML2_EXCEPTION =
        "org.springframework.security.saml2.provider.service.authentication.Saml2AuthenticationException";

    /** {@code OAuth2ErrorCodes} (6.0 to 7.2) and the codes of RFC 8628, which Spring Security has as literals. */
    private static final Set<String> OAUTH2_CODES = set("invalid_request", "unauthorized_client", "access_denied",
        "unsupported_response_type", "invalid_scope", "insufficient_scope", "invalid_token", "server_error",
        "temporarily_unavailable", "invalid_client", "invalid_grant", "unsupported_grant_type",
        "unsupported_token_type", "invalid_redirect_uri", "invalid_dpop_proof",
        "authorization_pending", "slow_down", "expired_token");

    /** {@code Saml2ErrorCodes} (6.0 to 7.2). */
    private static final Set<String> SAML2_CODES = set("unknown_response_class", "malformed_request_data",
        "malformed_response_data", "invalid_request", "invalid_response", "invalid_destination", "invalid_assertion",
        "invalid_signature", "subject_not_found", "username_not_found", "decryption_error", "invalid_issuer",
        "internal_validation_error", "relying_party_registration_not_found", "invalid_in_response_to");

    static final String F_ARG = "SEC_ARG";
    static final String F_RET = "SEC_RET";
    static final String F_ERR = "SEC_ERR";
    static final String F_MECH = "SEC_MECH";
    static final String F_OUTCOME = "SEC_OUTCOME";
    static final String F_REASON = "SEC_REASON";
    static final String F_DECISION = "SEC_DECISION";
    static final String F_DENIED = "SEC_DENIED";
    static final String F_TYPE = "SEC_TYPE";
    static final String F_GRANT = "SEC_GRANT";

    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final boolean trace;
    private final Map<String, String> mechanisms;
    private final CallMetric authentication;
    private final CounterMetric decisions;
    private final CallMetric tokens;
    private final CallMetric registrations;

    /**
     * Declares the group {@code security} and its metrics.
     *
     * @param mechanisms the mechanism table: {@link #MECHANISMS}, or a copy with more rows
     */
    public SecurityProbes(ModuleContext ctx, Map<String, String> mechanisms) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.group = ctx.group(GROUP);
        this.trace = ctx.require(TracerModule.class).traceEnabled();
        this.mechanisms = Collections.unmodifiableMap(new HashMap<String, String>(mechanisms));
        this.authentication = group.metrics().call("security.authentication.duration", "s",
            "security.authentication", MECHANISM);
        this.decisions = group.metrics().counter("security.authorization.decisions", "{decision}",
            "security.authorization", DECISION);
        this.tokens = group.metrics().call("security.token.validation.duration", "s", "security.token",
            TOKEN_TYPE);
        this.registrations = group.metrics().call("security.webauthn.registration.duration", "s",
            "security.webauthn");
    }

    /** @return the Probe Group {@code security} */
    public ProbeGroup group() {
        return group;
    }

    /**
     * @return Probe {@code SECURITY_AUTHENTICATION} on methods taking the request token as argument 1 and returning
     *         the result: mechanism from the token's class name, outcome {@code success} (non-null result),
     *         {@code none} (null) or {@code failure} (thrown; {@code failure_reason} and {@code error.type} are the
     *         known protocol error code of an OAuth 2.0 or SAML 2.0 failure, else the exception class name),
     *         {@code security.oauth2.grant_type} of an Authorization Server grant, metric
     *         {@code security.authentication.duration}
     */
    public SpyDefinition authentication(SpyMatcher... matchers) {
        return spy.instrument("SECURITY_AUTHENTICATION").guard(GUARD_AUTHENTICATION)
            .include(matchers)
            .onEnter(spy.fetchArg(F_ARG, 1), mechanism())
            .onReturn(spy.fetchRetVal(F_RET), authenticated(),
                trace ? spy.subchain(tracer.attr(MECHANISM, F_MECH), tracer.attr(AUTH_OUTCOME, F_OUTCOME),
                    tracer.attr(GRANT_TYPE, F_GRANT)) : null)
            .onError(spy.fetchError(F_ERR), failed(),
                trace ? spy.subchain(tracer.attr(MECHANISM, F_MECH), tracer.attr(AUTH_OUTCOME, F_OUTCOME),
                    tracer.attr(FAILURE_REASON, F_REASON), tracer.attr(GRANT_TYPE, F_GRANT)) : null)
            .onSubmit(spy.callStats(authentication, "T", F_MECH));
    }

    /**
     * @return Probe {@code SECURITY_AUTHORIZATION} on methods returning an authorization result: decision
     *         {@code granted}/{@code denied} from its {@code isGranted()}, {@code abstain} (null), {@code error}
     *         (thrown), counted in {@code security.authorization.decisions}; the attribute only for {@code denied},
     *         so a later grant never clears it
     */
    public SpyDefinition authorization(SpyMatcher... matchers) {
        return spy.instrument("SECURITY_AUTHORIZATION").guard(GUARD_AUTHORIZATION)
            .include(matchers)
            .onReturn(spy.fetchRetVal(F_RET), decided(), trace ? tracer.attr(DECISION, F_DENIED) : null)
            .onError(spy.put(F_DECISION, "error"))
            .onSubmit(spy.count(decisions, F_DECISION));
    }

    /**
     * @param name     Probe name
     * @param matcher  methods taking the token string and returning the validated token
     * @param type     {@code security.token.type}
     * @param invalids exact class names of the exceptions that mean an invalid token; any other exception is an
     *                 {@code error}
     * @return a token validation Probe (guard {@code security.token}): outcome {@code valid}, {@code invalid} or
     *         {@code error}, metric {@code security.token.validation.duration} whose errors are the thrown
     *         exception's class
     */
    public SpyDefinition token(String name, SpyMatcher matcher, String type, String... invalids) {
        return spy.instrument(name).guard(GUARD_TOKEN)
            .include(matcher)
            .onEnter(spy.put(F_TYPE, type))
            .onReturn(spy.put(F_OUTCOME, "valid"), trace ? tokenAttrs() : null)
            .onError(spy.fetchError(F_ERR), tokenFailed(invalids), trace ? tokenAttrs() : null)
            .onSubmit(spy.callStats(tokens, "T", F_TYPE));
    }

    /**
     * @param matchers methods taking an OAuth 2.0 grant request as argument 1 and calling the token endpoint
     * @return Probe {@code SECURITY_OAUTH2_TOKEN_CLIENT}, an outer client begin point of {@code http}: the one client
     *         Span of the token request, with {@code security.oauth2.grant_type}
     */
    public SpyDefinition tokenClient(HttpModule http, SpyMatcher... matchers) {
        return spy.instrument("SECURITY_OAUTH2_TOKEN_CLIENT").guard(HttpModule.CLIENT_GUARD)
            .include(matchers)
            .onEnter(spy.fetchArg(F_ARG, 1), grantRequest(), spy.put(HttpModule.F_METHOD, "POST"),
                http.clientBegin(null, null), http.clientAttr(null, GRANT_TYPE, F_GRANT))
            .onError(spy.fetchError(HttpModule.F_EX))
            .onSubmit(http.clientEnd());
    }

    /**
     * @param matchers methods of a CAS {@code TicketValidator} taking the ticket (never read) and returning the
     *                 assertion
     * @param invalids exact class names of the exceptions that mean a refused ticket
     * @return Probe {@code SECURITY_CAS_VALIDATE}, an outer client begin point of {@code http} when the validator has
     *         a server URL: the one client Span of the validation, with type {@code cas} and the outcome; metric
     *         {@code security.token.validation.duration}. The message of a failure may hold the ticket, so no record
     *         holds it ({@link HttpModule#F_HIDE_MESSAGE}).
     */
    public SpyDefinition casValidate(HttpModule http, SpyMatcher matchers, String... invalids) {
        SpyProcessor attrs = spy.subchain(http.clientAttr(null, TOKEN_TYPE, F_TYPE),
            http.clientAttr(null, TOKEN_OUTCOME, F_OUTCOME));
        return spy.instrument("SECURITY_CAS_VALIDATE").guard(HttpModule.CLIENT_GUARD)
            .include(matchers)
            .onEnter(spy.fetchArg(F_ARG, 0), spy.put(F_TYPE, "cas"), spy.put(HttpModule.F_METHOD, "GET"),
                spy.put(HttpModule.F_HIDE_MESSAGE, true), casUrl(http.clientBegin(null, null)))
            .onReturn(spy.put(F_OUTCOME, "valid"), attrs)
            .onError(spy.fetchError(F_ERR), spy.fetchError(HttpModule.F_EX), tokenFailed(invalids), attrs)
            .onSubmit(http.clientEnd(), spy.callStats(tokens, "T", F_TYPE));
    }

    /**
     * @param matchers methods registering a WebAuthn credential
     * @return Probe {@code SECURITY_WEBAUTHN_REGISTER}: {@code security.webauthn.registration.outcome}
     *         {@code success} or {@code failure} (thrown), metric {@code security.webauthn.registration.duration}
     *         whose errors are the exception class
     */
    public SpyDefinition webauthnRegister(SpyMatcher... matchers) {
        SpyProcessor attr = trace ? tracer.attr(REGISTRATION_OUTCOME, F_OUTCOME) : null;
        return spy.instrument("SECURITY_WEBAUTHN_REGISTER").guard(GUARD_WEBAUTHN)
            .include(matchers)
            .onReturn(spy.put(F_OUTCOME, "success"), attr)
            .onError(spy.fetchError(F_ERR), failed(), attr)
            .onSubmit(spy.callStats(registrations, "T"));
    }

    private SpyProcessor tokenAttrs() {
        return spy.subchain(tracer.attr(TOKEN_TYPE, F_TYPE), tracer.attr(TOKEN_OUTCOME, F_OUTCOME));
    }

    /**
     * @return {@code SEC_MECH} from the class name of {@code SEC_ARG} ({@value #OTHER} when unknown or null), and
     *         {@code SEC_GRANT} from the grant type of an Authorization Server grant token
     */
    SpyProcessor mechanism() {
        return rec -> {
            Object token = rec.get(F_ARG);
            String type = className(token);
            String m = type != null ? mechanisms.get(type) : null;
            rec.put(F_MECH, m != null ? m : OTHER);
            if (type != null && GRANT_TOKENS.contains(type)) {
                rec.put(F_GRANT, dyn.call(dyn.call(token, "getGrantType"), "getValue"));
            }
            return rec;
        };
    }

    static SpyProcessor authenticated() {
        return rec -> {
            rec.put(F_OUTCOME, rec.get(F_RET) != null ? "success" : "none");
            return rec;
        };
    }

    /** @return outcome {@code failure}, with the reason (see {@link #reason}) also as the metric's error type */
    SpyProcessor failed() {
        return rec -> {
            rec.put(F_OUTCOME, "failure");
            String type = reason(rec.get(F_ERR));
            if (type != null) {
                rec.put(F_REASON, type);
                rec.put(Spy.ERROR_TYPE, type);
            }
            return rec;
        };
    }

    /** @return {@code SEC_GRANT} and {@code URL} (the token endpoint) from the grant request in {@code SEC_ARG} */
    SpyProcessor grantRequest() {
        return rec -> {
            Object request = rec.get(F_ARG);
            rec.put(F_GRANT, dyn.call(dyn.call(request, "getGrantType"), "getValue"));
            rec.put(HttpModule.F_URL, dyn.call(dyn.call(dyn.call(request, "getClientRegistration"),
                "getProviderDetails"), "getTokenUri"));
            return rec;
        };
    }

    /**
     * @param begin begins the client request
     * @return {@code URL} from the validator in {@code SEC_ARG}, then {@code begin}; a validator without a server URL
     *         (it checks the ticket itself) begins nothing
     */
    SpyProcessor casUrl(final SpyProcessor begin) {
        return rec -> {
            Object validator = rec.get(F_ARG);
            // get, not call: a validator without a server URL is no fault to warn about
            Object prefix = dyn.get(validator, "casServerUrlPrefix");
            if (!(prefix instanceof String)) {
                return rec;
            }
            Object suffix = dyn.call(validator, "getUrlSuffix");
            String url = (String) prefix;
            rec.put(HttpModule.F_URL, suffix == null ? url : url.endsWith("/") ? url + suffix : url + "/" + suffix);
            return begin.process(rec);
        };
    }

    /** @return {@code SEC_DECISION} (and {@code SEC_DENIED} for a denial) from the result in {@code SEC_RET} */
    SpyProcessor decided() {
        return rec -> {
            Object result = rec.get(F_RET);
            if (result == null) {
                rec.put(F_DECISION, "abstain");
                return rec;
            }
            Object granted = dyn.call(result, "isGranted");
            if (Boolean.TRUE.equals(granted)) {
                rec.put(F_DECISION, "granted");
            } else if (Boolean.FALSE.equals(granted)) {
                rec.put(F_DECISION, "denied");
                rec.put(F_DENIED, "denied");
            }
            return rec;
        };
    }

    static SpyProcessor tokenFailed(String... invalids) {
        final Set<String> invalid = new HashSet<String>(Arrays.asList(invalids));
        return rec -> {
            String type = className(rec.get(F_ERR));
            rec.put(F_OUTCOME, type != null && invalid.contains(type) ? "invalid" : "error");
            if (type != null) {
                rec.put(Spy.ERROR_TYPE, type);
            }
            return rec;
        };
    }

    /**
     * @return the protocol error code of an OAuth 2.0 or SAML 2.0 failure when it is a known one, so that labels stay
     *         bounded; else the exception class name
     */
    private String reason(Object ex) {
        String type = className(ex);
        if (type == null) {
            return null;
        }
        boolean oauth2 = OAUTH2_EXCEPTIONS.contains(type);
        if (!oauth2 && !SAML2_EXCEPTION.equals(type)) {
            return type;
        }
        Object code = dyn.call(dyn.call(ex, oauth2 ? "getError" : "getSaml2Error"), "getErrorCode");
        return code instanceof String && (oauth2 ? OAUTH2_CODES : SAML2_CODES).contains(code) ? (String) code : type;
    }

    private static Set<String> set(String... values) {
        return Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(values)));
    }

    static String className(Object o) {
        return o != null ? o.getClass().getName() : null;
    }
}
