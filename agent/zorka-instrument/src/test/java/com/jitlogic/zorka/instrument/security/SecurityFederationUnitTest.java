package com.jitlogic.zorka.instrument.security;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Federated and token-issuing authentication through the fakes: the mechanism rows, grant types and protocol error
 * codes of {@code SECURITY_AUTHENTICATION}, and the Probes of the OAuth2 token client, CAS and Kerberos ticket
 * validation and WebAuthn registration.
 */
public class SecurityFederationUnitTest extends SecurityTestBase {

    static final String FED = "com.example.securityapp.FederationScenarios";
    static final String S = "org.springframework.security.";
    static final String AS = S + "oauth2.server.authorization.authentication.";
    static final String OIDC = S + "oauth2.server.authorization.oidc.authentication.";
    static final String SECRET = "mk7secret";
    static final String GRANT_TYPE = "security.oauth2.grant_type";

    /** Token class, mechanism, grant type (null: no Authorization Server grant). */
    private static final String[][] TOKENS = {
        {S + "oauth2.client.authentication.OAuth2LoginAuthenticationToken", "oauth2_login", null},
        {S + "oauth2.client.authentication.OAuth2AuthorizationCodeAuthenticationToken", "oauth2_login", null},
        {AS + "OAuth2ClientAuthenticationToken", "oauth2_client_authentication", null},
        {AS + "OAuth2AuthorizationCodeRequestAuthenticationToken", "oauth2_authorization", null},
        {AS + "OAuth2AuthorizationConsentAuthenticationToken", "oauth2_authorization", null},
        {AS + "OAuth2PushedAuthorizationRequestAuthenticationToken", "oauth2_authorization", null},
        {AS + "OAuth2AuthorizationCodeAuthenticationToken", "oauth2_authorization_code", "authorization_code"},
        {AS + "OAuth2ClientCredentialsAuthenticationToken", "oauth2_client_credentials", "client_credentials"},
        {AS + "OAuth2RefreshTokenAuthenticationToken", "oauth2_refresh_token", "refresh_token"},
        {AS + "OAuth2DeviceCodeAuthenticationToken", "oauth2_device_code",
            "urn:ietf:params:oauth:grant-type:device_code"},
        {AS + "OAuth2TokenExchangeAuthenticationToken", "oauth2_token_exchange",
            "urn:ietf:params:oauth:grant-type:token-exchange"},
        {AS + "OAuth2DeviceAuthorizationRequestAuthenticationToken", "oauth2_device_authorization", null},
        {AS + "OAuth2DeviceVerificationAuthenticationToken", "oauth2_device_authorization", null},
        {AS + "OAuth2DeviceAuthorizationConsentAuthenticationToken", "oauth2_device_authorization", null},
        {AS + "OAuth2TokenIntrospectionAuthenticationToken", "oauth2_introspection", null},
        {AS + "OAuth2TokenRevocationAuthenticationToken", "oauth2_revocation", null},
        {OIDC + "OidcUserInfoAuthenticationToken", "oidc", null},
        {OIDC + "OidcClientRegistrationAuthenticationToken", "oidc", null},
        {OIDC + "OidcLogoutAuthenticationToken", "oidc", null},
        {S + "saml2.provider.service.authentication.Saml2AuthenticationToken", "saml2", null},
        {S + "cas.authentication.CasServiceTicketAuthenticationToken", "cas", null},
        {S + "kerberos.authentication.KerberosServiceRequestToken", "kerberos", null},
        {S + "web.webauthn.authentication.WebAuthnAuthenticationRequestToken", "webauthn", null},
    };

    static final String GRANT = AS + "OAuth2ClientCredentialsAuthenticationToken";

    @SuppressWarnings("unchecked")
    private Map<String, Object> fed(String entry, Object... args) {
        return (Map<String, Object>) app.call(FED, entry, args);
    }

    /** Everything the agent exported: Span attributes, metric labels, Zabbix discovery. */
    private String exported() {
        StringBuilder all = new StringBuilder(describe(out));
        for (String l : scrape()) {
            all.append(l).append('\n');
        }
        for (String k : new String[] {"security.authentication.discovery", "security.token.discovery",
            "http.client.discovery"}) {
            all.append(zabbixRaw(k)).append('\n');
        }
        return all.toString();
    }

    // ------------------------------------------------------------------ (a)

    @Test
    public void everyFederatedTokenClassGivesItsMechanismAndGrantType() {
        start();
        for (String[] t : TOKENS) {
            out.clear();
            Map<String, Object> r = fed("authenticate", t[0], null, null, SECRET, "parent");

            assertEquals(t[0], Boolean.TRUE, r.get("result"));
            TraceRecord span = onlySpan("http");
            assertEquals(t[0], t[1], attr(span, "security.authentication.mechanism"));
            assertEquals(t[0], "success", attr(span, "security.authentication.outcome"));
            assertEquals(t[0], t[2], attr(span, GRANT_TYPE));
        }
        assertEquals(1L, zabbix("security.authentication.calls[saml2]"));
        assertEquals(3L, zabbix("security.authentication.calls[oidc]"));
        assertEquals(0L, zabbix("security.authentication.calls[other]"));
        String all = exported();
        assertFalse(all, all.contains(SECRET));
    }

    private void assertReason(String kind, String code, String reason) {
        out.clear();
        Map<String, Object> r = fed("authenticate", GRANT, kind, code, SECRET, "parent");

        assertEquals(Boolean.TRUE, r.get("sameThrown"));
        TraceRecord span = onlySpan("http");
        assertEquals("failure", attr(span, "security.authentication.outcome"));
        assertEquals(kind + " " + code, reason, attr(span, "security.authentication.failure_reason"));
        assertEquals("client_credentials", attr(span, GRANT_TYPE));
        List<String> lines = scrape();
        assertEquals(kind + " " + code, 1.0, value(lines, SecurityModuleUnitTest.AUTH_COUNT,
            SecurityModuleUnitTest.mech("oauth2_client_credentials"), SecurityModuleUnitTest.errorType(reason)), 0);
    }

    @Test
    public void aKnownProtocolErrorCodeIsTheReasonAndTheErrorType() {
        start();
        assertReason("oauth2", "invalid_grant", "invalid_grant");
        assertReason("oauth2", "authorization_pending", "authorization_pending");
        assertReason("authorizationRequest", "invalid_scope", "invalid_scope");
        assertReason("saml2", "invalid_signature", "invalid_signature");
    }

    @Test
    public void anyOtherCodeGivesTheClassName() {
        start();
        assertReason("oauth2", "code-of-the-idp", S + "oauth2.core.OAuth2AuthenticationException");
        assertReason("saml2", "invalid_grant",
            S + "saml2.provider.service.authentication.Saml2AuthenticationException");
    }

    @Test
    public void aMissingErrorGivesTheClassName() {
        start();
        assertReason("noError", null, S + "oauth2.core.OAuth2AuthenticationException");
    }

    @Test
    public void theResourceServersSubclassKeepsItsClassName() {
        start();
        assertReason("bearer", null, S + "oauth2.server.resource.InvalidBearerTokenException");
    }

    // ------------------------------------------------------------------ (b)

    static final String TOKEN_URI = "http://idp.test:8080/realms/x/token";

    @Test
    public void aTokenRequestIsOneClientSpanWithTheGrantTypeAndTheWireCallOnlyAddsTheStatus() {
        start();
        Map<String, Object> r = fed("tokenRequest", TOKEN_URI + "?secret=" + SECRET, 200, null, null, SECRET, "");

        assertEquals(Boolean.TRUE, r.get("result"));
        TraceRecord span = onlySpan("http");
        assertEquals("CLIENT", attr(span, "span.kind"));
        assertEquals("POST", attr(span, "http.request.method"));
        assertEquals(TOKEN_URI, attr(span, "url.full"));
        assertEquals("200", attr(span, "http.response.status_code"));
        assertEquals("client_credentials", attr(span, GRANT_TYPE));
        assertNull(attr(span, "error.type"));
        assertEquals(1L, zabbix("http.client.calls[]"));
        assertEquals(1L, zabbix("http.client.calls[POST,idp.test,200]"));
        String all = exported();
        assertFalse(all, all.contains(SECRET));
    }

    @Test
    public void aFailedTokenRequestIsOneErrorOfTheClientSpan() {
        start();
        Map<String, Object> r = fed("tokenRequest", TOKEN_URI, 401, "oauth2", "invalid_client", "refused", "");

        assertEquals(Boolean.TRUE, r.get("sameThrown"));
        TraceRecord span = onlySpan("http");
        assertEquals(S + "oauth2.core.OAuth2AuthenticationException", attr(span, "error.type"));
        assertEquals("401", attr(span, "http.response.status_code"));
        assertEquals("client_credentials", attr(span, GRANT_TYPE));
        assertEquals(1L, zabbix("http.client.calls[]"));
        assertEquals(1L, zabbix("http.client.errors[]"));
    }

    @Test
    public void aSuccessfulTokenRequestOverAnUnobservedHttpClientIsCounted() {
        start();
        fed("tokenRequest", TOKEN_URI, 0, null, null, SECRET, "");

        assertEquals(1L, zabbix("http.client.calls[]"));
        assertEquals(1L, zabbix("http.client.calls[POST,idp.test]"));
        fed("tokenRequest", null, 0, null, null, SECRET, "");
        assertEquals("also when the token URI cannot be read", 2L, zabbix("http.client.calls[]"));
        assertEquals(0L, zabbix("http.client.errors[]"));
    }

    @Test
    public void withoutHttpTracesATokenRequestIsOnlyCounted() {
        start("http.trace", "no");
        fed("tokenRequest", TOKEN_URI, 200, null, null, SECRET, "");

        assertTrue(describe(out), spans("http").isEmpty());
        assertEquals(1L, zabbix("http.client.calls[]"));
    }

    // ------------------------------------------------------------------ (c)

    static final String CAS = "http://cas.test:8443/cas";

    private TraceRecord casSpan(String failure, String outcome) {
        out.clear();
        Map<String, Object> r = fed("casValidate", CAS, failure, "ST-" + SECRET, "");

        assertEquals(failure == null ? r.get("result") : r.get("sameThrown"), Boolean.TRUE);
        TraceRecord span = onlySpan("http");
        assertEquals("CLIENT", attr(span, "span.kind"));
        assertEquals("GET", attr(span, "http.request.method"));
        assertEquals(CAS + "/p3/serviceValidate", attr(span, "url.full"));
        assertEquals("200", attr(span, "http.response.status_code"));
        assertEquals("cas", attr(span, "security.token.type"));
        assertEquals(outcome, attr(span, "security.token.outcome"));
        assertNull(attr(span, "exception.message"));
        List<String> texts = recordedTexts(); // the Call Tree included
        assertFalse(texts.toString(), texts.toString().contains(SECRET));
        return span;
    }

    @Test
    public void casTicketOutcomesAreOneClientSpanEachAndTheTicketIsNowhere() {
        start();
        String cas = "org.apereo.cas.client.validation.";
        assertNull(attr(casSpan(null, "valid"), "error.type"));
        assertEquals(cas + "TicketValidationException", attr(casSpan("refused", "invalid"), "error.type"));
        assertEquals(cas + "InvalidProxyChainTicketValidationException",
            attr(casSpan("proxy", "invalid"), "error.type"));
        assertEquals("java.lang.IllegalStateException", attr(casSpan("other", "error"), "error.type"));

        List<String> lines = scrape();
        String type = SecurityModuleUnitTest.tokenType("cas");
        assertEquals(1.0, value(lines, SecurityModuleUnitTest.TOKEN_COUNT, type), 0);
        assertEquals(1.0, value(lines, SecurityModuleUnitTest.TOKEN_COUNT, type,
            SecurityModuleUnitTest.errorType(cas + "TicketValidationException")), 0);
        assertEquals(4L, zabbix("security.token.calls[cas]"));
        assertEquals(3L, zabbix("security.token.errors[cas]"));
        assertEquals(4L, zabbix("http.client.calls[]"));
        String all = exported();
        assertFalse(all, all.contains(SECRET));
    }

    @Test
    public void aValidatorWithoutAServerUrlOpensNoSpanAndIsStillCounted() {
        start();
        Map<String, Object> r = fed("casValidate", null, null, "ST-" + SECRET, "");

        assertEquals(Boolean.TRUE, r.get("result"));
        assertTrue(describe(out), spans("http").isEmpty());
        assertEquals(1L, zabbix("security.token.calls[cas]"));
        assertEquals(0L, zabbix("http.client.calls[]"));
    }

    private static final String VALIDATION = "org.apereo.cas.client.validation.";

    /** CAS failure kind and the stored exceptions a record of it must have, so the walk proves something. */
    private static final String[][] CAS_FAILURES = {
        {"refused", VALIDATION + "TicketValidationException: null"},
        {"proxy", VALIDATION + "InvalidProxyChainTicketValidationException: null"},
        {"http", "java.lang.RuntimeException: null", "java.io.IOException: null"},
    };

    /** A validation inside a servlet request fails: no submitted record holds the ticket. */
    private List<String> assertNoTicketInAnyRecord(String prefix, String[] failure, String leaves) {
        out.clear();
        assertNotNull(app.call(FED, "casServlet", prefix, failure[0], "ST-" + SECRET, leaves));

        List<String> texts = recordedTexts();
        String what = failure[0] + " " + leaves + " " + texts;
        assertFalse(what, texts.toString().contains(SECRET));
        for (int i = 1; i < failure.length; i++) {
            assertTrue(what, texts.contains(failure[i]));
        }
        return texts;
    }

    private void assertNoTicketWhateverFails(String prefix) {
        for (String[] failure : CAS_FAILURES) {
            assertNoTicketInAnyRecord(prefix, failure, "itself");
            assertNoTicketInAnyRecord(prefix, failure, "wrapped");
        }
    }

    @Test
    public void noRecordHoldsTheMessageOfAFailedCasValidation() {
        start("tracer.exception.message.exclude", "");
        assertNoTicketWhateverFails(CAS);
        // a frame below the hooked method threw the failure too, before the Probe could see it
        assertTrue(methods(out), methods(out).contains(" retrieveResponseFromServer "));
    }

    /** Starts a trace at {@code casServlet}, for the cases where {@code http} begins none. */
    private void traceCasServlet() {
        SpyLib spy = f.agent().getSpyLib();
        spy.add(spy.instrument("TEST_CAS_TRACE")
            .onEnter(f.agent().getTracerLib().begin("test"))
            .include(spy.byMethod(FED, "casServlet")));
    }

    @Test
    public void norWhenHttpRecordsNoSpan() {
        start("tracer.exception.message.exclude", "", "http.trace", "no");
        traceCasServlet();
        assertNoTicketWhateverFails(CAS);
    }

    @Test
    public void norWithAValidatorWithoutAServerUrl() {
        start("tracer.exception.message.exclude", "");
        traceCasServlet();
        assertNoTicketWhateverFails(null);
    }

    @Test
    public void anExceptionThatHasNothingToDoWithCasKeepsItsMessage() {
        start("tracer.exception.message.exclude", "");
        List<String> texts = assertNoTicketInAnyRecord(CAS, CAS_FAILURES[0], "unrelated");

        assertTrue(texts.toString(), texts.contains("java.lang.IllegalStateException: unrelated failure"));
    }

    @Test
    public void withTheGroupOffTheDefaultListHidesTheCasClientsExceptions() {
        start("security.instrument", "no");

        assertNoTicketInAnyRecord(CAS, CAS_FAILURES[0], "itself");
        assertNoTicketInAnyRecord(CAS, CAS_FAILURES[0], "wrapped");
        // the group is off: no Probe marked the exception
        assertFalse(recordedTexts().toString(), recordedTexts().toString().contains("security.token.type"));
    }

    /** Method names of every record and of its Call Tree. */
    private String methods(List<TraceRecord> records) {
        StringBuilder ret = new StringBuilder(" ");
        for (TraceRecord r : records) {
            ret.append(name(r.getMethodId())).append(' ');
            for (int i = 0; i < r.numChildren(); i++) {
                ret.append(methods(Collections.singletonList(r.getChild(i))).trim()).append(' ');
            }
        }
        return ret.toString();
    }

    // ------------------------------------------------------------------ (d)

    private void assertKerberos(String failure, String outcome) {
        out.clear();
        Map<String, Object> r = fed("kerberosValidate", failure, SECRET, "parent");

        assertEquals(failure == null ? r.get("result") : r.get("sameThrown"), Boolean.TRUE);
        TraceRecord span = onlySpan("http");
        assertEquals("kerberos", attr(span, "security.token.type"));
        assertEquals(outcome, attr(span, "security.token.outcome"));
    }

    @Test
    public void kerberosTicketOutcomes() {
        start();
        assertKerberos(null, "valid");
        assertKerberos("bad", "invalid");
        assertKerberos("config", "error");

        List<String> lines = scrape();
        String type = SecurityModuleUnitTest.tokenType("kerberos");
        assertEquals(1.0, value(lines, SecurityModuleUnitTest.TOKEN_COUNT, type), 0);
        assertEquals(1.0, value(lines, SecurityModuleUnitTest.TOKEN_COUNT, type,
            SecurityModuleUnitTest.errorType(SecurityModuleUnitTest.BAD_CREDENTIALS)), 0);
        assertEquals(1.0, value(lines, SecurityModuleUnitTest.TOKEN_COUNT, type,
            SecurityModuleUnitTest.errorType("java.lang.IllegalStateException")), 0);
        assertEquals(3L, zabbix("security.token.calls[kerberos]"));
        String all = exported();
        assertFalse(all, all.contains(SECRET));
    }

    // ------------------------------------------------------------------ (e)

    static final String REGISTRATIONS = "security_webauthn_registration_duration_seconds_count";
    static final String REGISTRATION_OUTCOME = "security.webauthn.registration.outcome";

    @Test
    public void webAuthnRegistrationOutcomesCountOnceThroughADecorator() {
        start();
        assertEquals(Boolean.TRUE, fed("webauthnRegister", null, SECRET, "parent").get("result"));
        assertEquals("success", attr(onlySpan("http"), REGISTRATION_OUTCOME));
        out.clear();
        assertEquals(Boolean.TRUE, fed("webauthnRegister", "other", SECRET, "parent").get("sameThrown"));
        assertEquals("failure", attr(onlySpan("http"), REGISTRATION_OUTCOME));

        List<String> lines = scrape();
        double all = 0;
        double failed = 0;
        for (String l : lines) {
            if (l.startsWith(REGISTRATIONS)) {
                double v = Double.parseDouble(l.substring(l.lastIndexOf(' ') + 1));
                all += v;
                failed += l.contains(SecurityModuleUnitTest.errorType("java.lang.IllegalStateException")) ? v : 0;
            }
        }
        assertEquals(lines.toString(), 2.0, all, 0);
        assertEquals(lines.toString(), 1.0, failed, 0);
        assertEquals(2L, zabbix("security.webauthn.calls[]"));
        assertEquals(1L, zabbix("security.webauthn.errors[]"));
        assertFalse(exported(), exported().contains(SECRET));
    }
}
