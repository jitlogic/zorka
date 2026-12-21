package com.jitlogic.zorka.instrument.security;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Probes of {@code security} on real instrumented calls through the fakes (AC 3, (a)–(g)). */
public class SecurityModuleUnitTest extends SecurityTestBase {

    static final String AUTH_COUNT = "security_authentication_duration_seconds_count";
    static final String BAD_CREDENTIALS = "org.springframework.security.authentication.BadCredentialsException";

    static String mech(String m) {
        return "security_authentication_mechanism=\"" + m + "\"";
    }

    static String errorType(String t) {
        return "error_type=\"" + t + "\"";
    }

    // ------------------------------------------------------------------ (a)

    @Test
    public void aNestedProviderManagerSuccessIsOneRecordAndSetsTheSpanAttributes() {
        start();
        Map<String, Object> r = authenticate("password", "success", "alice", "pw", "parent,nested");

        assertEquals(Boolean.TRUE, r.get("result"));
        List<String> lines = scrape();
        assertEquals(1.0, value(lines, AUTH_COUNT, mech("password")), 0);
        assertEquals(0.0, value(lines, AUTH_COUNT, mech("password"), errorType(BAD_CREDENTIALS)), 0);
        assertEquals(1L, zabbix("security.authentication.calls[password]"));
        assertEquals(0L, zabbix("security.authentication.errors[password]"));
        TraceRecord span = onlySpan("http");
        assertEquals("password", attr(span, "security.authentication.mechanism"));
        assertEquals("success", attr(span, "security.authentication.outcome"));
        assertNull(attr(span, "security.authentication.failure_reason"));
    }

    @Test
    public void aNestedProviderManagerFailureIsOneErrorWithTheExceptionClass() {
        start();
        Map<String, Object> r = authenticate("password", "failure", "alice", "pw", "parent,nested");

        assertEquals(BAD_CREDENTIALS, r.get("thrown"));
        assertEquals(Boolean.TRUE, r.get("sameThrown"));
        List<String> lines = scrape();
        assertEquals(1.0, value(lines, AUTH_COUNT, mech("password"), errorType(BAD_CREDENTIALS)), 0);
        assertEquals(0.0, value(lines, AUTH_COUNT, mech("password")), 0);
        assertEquals(1L, zabbix("security.authentication.calls[password]"));
        assertEquals(1L, zabbix("security.authentication.errors[password]"));
        TraceRecord span = onlySpan("http");
        assertEquals("failure", attr(span, "security.authentication.outcome"));
        assertEquals(BAD_CREDENTIALS, attr(span, "security.authentication.failure_reason"));
    }

    @Test
    public void aNullResultIsOutcomeNoneAndNoError() {
        start();
        Map<String, Object> r = authenticate("password", "none", "alice", "pw", "parent");

        assertEquals(Boolean.TRUE, r.get("result"));
        assertEquals(1.0, value(scrape(), AUTH_COUNT, mech("password")), 0);
        TraceRecord span = onlySpan("http");
        assertEquals("none", attr(span, "security.authentication.outcome"));
    }

    // ------------------------------------------------------------------ (b)

    @Test
    public void everyRowOfTheMechanismTableAndAnUnknownTokenClass() {
        start();
        String[] mechanisms = {"password", "bearer", "pre_authenticated", "remember_me", "one_time_token",
            "anonymous"};
        for (String m : mechanisms) {
            authenticate(m, "success", "alice", "pw", "");
        }
        authenticate("custom", "success", "alice", "pw", "");

        List<String> lines = scrape();
        for (String m : mechanisms) {
            assertEquals(m, 1.0, value(lines, AUTH_COUNT, mech(m)), 0);
        }
        assertEquals(1.0, value(lines, AUTH_COUNT, mech("other")), 0);
        assertTrue(String.valueOf(zabbixRaw("security.authentication.discovery")).contains("one_time_token"));
    }

    @Test
    public void bothBearerTokenClassesOfSixXAreBearer() {
        assertEquals("bearer", SecurityProbes.MECHANISMS.get(
            "org.springframework.security.oauth2.server.resource.BearerTokenAuthenticationToken"));
        assertEquals("bearer", SecurityProbes.MECHANISMS.get(
            "org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken"));
    }

    // ------------------------------------------------------------------ (c)

    static final String DECISIONS = "security_authorization_decisions_total";

    static String decision(String d) {
        return "security_authorization_decision=\"" + d + "\"";
    }

    private void assertDecisions(String shape) {
        start();
        String[] decisions = {"granted", "denied", "abstain", "error"};
        for (String d : decisions) {
            Map<String, Object> r = authorize(shape, d, "alice", "parent");
            if ("error".equals(d)) {
                assertEquals(shape, Boolean.TRUE, r.get("sameThrown"));
            } else {
                assertEquals(shape + " " + d, Boolean.TRUE, r.get("result"));
            }
        }
        List<String> lines = scrape();
        for (String d : decisions) {
            assertEquals(shape + " " + d, 1.0, value(lines, DECISIONS, decision(d)), 0);
            assertEquals(shape + " " + d, 1L, zabbix("security.authorization.count[" + d + "]"));
        }
        List<TraceRecord> spans = spans("http");
        assertEquals(describe(out), 4, spans.size());
        List<Object> attrs = new ArrayList<Object>();
        for (TraceRecord s : spans) {
            attrs.add(attr(s, "security.authorization.decision"));
        }
        assertEquals(shape, java.util.Arrays.asList(null, "denied", null, null), attrs);
    }

    @Test
    public void checkOfASixXManagerCountsEachDecisionOnceAndOnlyDeniedSetsTheAttribute() {
        assertDecisions("check");
    }

    @Test
    public void authorizeOfASevenXManagerCountsEachDecisionOnce() {
        assertDecisions("authorize");
    }

    @Test
    public void theDefaultAuthorizeOverASixXCheckCountsOnce() {
        assertDecisions("checkViaAuthorize");
    }

    @Test
    public void aBridgeAndItsTypedMethodCountOnce() {
        assertDecisions("typed");
    }

    @Test
    public void aDelegatingManagerCountsOnce() {
        assertDecisions("delegating");
    }

    @Test
    public void aGrantAfterADenialInTheSameSpanKeepsTheDenial() {
        start();
        app.call(APP, "authorizeTwice", "alice");

        TraceRecord span = onlySpan("http");
        assertEquals("denied", attr(span, "security.authorization.decision"));
        List<String> lines = scrape();
        assertEquals(1.0, value(lines, DECISIONS, decision("denied")), 0);
        assertEquals(1.0, value(lines, DECISIONS, decision("granted")), 0);
    }

    // ------------------------------------------------------------------ (d)

    static final String TOKEN_COUNT = "security_token_validation_duration_seconds_count";

    static String tokenType(String t) {
        return "security_token_type=\"" + t + "\"";
    }

    private void assertToken(String type, String exception, String outcome) {
        out.clear();
        Map<String, Object> r = validate(type, exception, "tok", "parent");
        if (exception.equals("valid")) {
            assertEquals(Boolean.TRUE, r.get("result"));
        } else {
            assertEquals(Boolean.TRUE, r.get("sameThrown"));
        }
        TraceRecord span = onlySpan("http");
        assertEquals(type, attr(span, "security.token.type"));
        assertEquals(type + " " + exception, outcome, attr(span, "security.token.outcome"));
    }

    @Test
    public void jwtOutcomes() {
        start();
        assertToken("jwt", "valid", "valid");
        assertToken("jwt", "BadJwtException", "invalid");
        assertToken("jwt", "JwtValidationException", "invalid");
        assertToken("jwt", "JwtException", "error");
        assertToken("jwt", "IllegalStateException", "error");

        List<String> lines = scrape();
        assertEquals(1.0, value(lines, TOKEN_COUNT, tokenType("jwt")), 0);
        assertEquals(1.0, value(lines, TOKEN_COUNT, tokenType("jwt"),
            errorType("org.springframework.security.oauth2.jwt.BadJwtException")), 0);
        assertEquals(1.0, value(lines, TOKEN_COUNT, tokenType("jwt"),
            errorType("org.springframework.security.oauth2.jwt.JwtValidationException")), 0);
        assertEquals(1.0, value(lines, TOKEN_COUNT, tokenType("jwt"),
            errorType("org.springframework.security.oauth2.jwt.JwtException")), 0);
        assertEquals(1.0, value(lines, TOKEN_COUNT, tokenType("jwt"), errorType("java.lang.IllegalStateException")),
            0);
        assertEquals(5L, zabbix("security.token.calls[jwt]"));
        assertEquals(4L, zabbix("security.token.errors[jwt]"));
    }

    @Test
    public void opaqueOutcomes() {
        start();
        assertToken("opaque", "valid", "valid");
        assertToken("opaque", "BadOpaqueTokenException", "invalid");
        assertToken("opaque", "OAuth2IntrospectionException", "error");

        List<String> lines = scrape();
        assertEquals(1.0, value(lines, TOKEN_COUNT, tokenType("opaque")), 0);
        assertEquals(3L, zabbix("security.token.calls[opaque]"));
        assertEquals(2L, zabbix("security.token.errors[opaque]"));
    }

    @Test
    public void aDelegatingDecoderIsOneValidation() {
        start();
        validate("jwt", "valid", "tok", "nested");
        validate("opaque", "valid", "tok", "nested");

        List<String> lines = scrape();
        assertEquals(1.0, value(lines, TOKEN_COUNT, tokenType("jwt")), 0);
        assertEquals(1.0, value(lines, TOKEN_COUNT, tokenType("opaque")), 0);
    }

    // ------------------------------------------------------------------ (e)

    @Test
    public void withoutASpanOnlyTheMetricsChange() {
        start();
        authenticate("password", "failure", "alice", "pw", "");
        authorize("check", "denied", "alice", "");
        validate("jwt", "BadJwtException", "tok", "");

        assertTrue(describe(out), out.isEmpty());
        List<String> lines = scrape();
        assertEquals(1.0, value(lines, AUTH_COUNT, mech("password"), errorType(BAD_CREDENTIALS)), 0);
        assertEquals(1.0, value(lines, DECISIONS, decision("denied")), 0);
        assertEquals(1L, zabbix("security.token.calls[jwt]"));
    }

    @Test
    public void attributesLandOnTheCurrentSpanOnly() {
        start();
        authenticate("bearer", "success", "alice", "pw", "parent");
        validate("jwt", "valid", "tok", "parent");

        List<TraceRecord> spans = spans("http");
        assertEquals(2, spans.size());
        assertEquals("bearer", attr(spans.get(0), "security.authentication.mechanism"));
        assertNull(attr(spans.get(0), "security.token.type"));
        assertEquals("jwt", attr(spans.get(1), "security.token.type"));
        assertNull(attr(spans.get(1), "security.authentication.mechanism"));
    }

    @Test
    public void withTheTracerOffOnlyTheMetricsChange() {
        start(false);
        authenticate("password", "success", "alice", "pw", "parent");

        assertEquals(1.0, value(scrape(), AUTH_COUNT, mech("password")), 0);
    }

    // ------------------------------------------------------------------ (f)

    static final String MARK = "mk7secret";

    @Test
    public void noAttributeLabelOrZabbixValueCarriesTheTokenPasswordOrPrincipal() {
        start();
        String user = "user-" + MARK;
        String pass = "pass-" + MARK;
        String token = "tok-" + MARK;
        for (String m : new String[] {"password", "bearer", "custom"}) {
            authenticate(m, "success", user, pass, "parent");
            authenticate(m, "failure", user, pass, "parent");
        }
        authorize("check", "denied", user, "parent");
        authorize("authorize", "error", user, "parent");
        for (String e : new String[] {"valid", "BadJwtException", "JwtException"}) {
            validate("jwt", e, token, "parent");
        }
        for (String e : new String[] {"valid", "BadOpaqueTokenException"}) {
            validate("opaque", e, token, "parent");
        }

        StringBuilder all = new StringBuilder(describe(out));
        for (String l : scrape()) {
            all.append(l).append('\n');
        }
        for (String k : new String[] {"security.authentication.discovery", "security.authorization.discovery",
            "security.token.discovery"}) {
            all.append(zabbixRaw(k)).append('\n');
        }
        assertTrue(all.toString(), all.indexOf("security_") >= 0);
        assertFalse(all.toString(), all.indexOf(MARK) >= 0);
    }

    // ------------------------------------------------------------------ (g)

    @Test
    public void withTheGroupOffNoProbeIsRegisteredAndNoMetricExported() {
        start("security.instrument", "no");
        authenticate("password", "success", "alice", "pw", "parent");
        authorize("check", "denied", "alice", "parent");
        validate("jwt", "valid", "tok", "parent");

        for (String l : scrape()) {
            assertFalse(l, l.startsWith("security_"));
        }
        List<TraceRecord> spans = spans("http");
        assertEquals(3, spans.size());
        for (TraceRecord span : spans) {
            assertNull(attr(span, "security.authentication.mechanism"));
            assertNull(attr(span, "security.authorization.decision"));
            assertNull(attr(span, "security.token.type"));
        }
        for (String name : f.sdefs().keySet()) {
            assertFalse(name, name.startsWith("SECURITY_"));
        }
    }
}
