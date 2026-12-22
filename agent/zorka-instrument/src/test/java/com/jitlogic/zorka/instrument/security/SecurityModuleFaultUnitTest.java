package com.jitlogic.zorka.instrument.security;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.instrument.http.HttpModule;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

/**
 * Hostile application objects in each Probe of {@code security}: a token whose getters and {@code toString} throw,
 * failures whose {@code getMessage} throws, a result whose {@code isGranted()} throws. The faked call's return value
 * and exception stay the same.
 */
public class SecurityModuleFaultUnitTest extends SecurityTestBase {

    @Test
    public void authenticationWithAHostileToken() {
        start();
        Map<String, Object> r = authenticate("hostile", "success", null, null, "parent,nested");

        assertEquals(Boolean.TRUE, r.get("result"));
        assertNull(r.get("thrown"));
        assertEquals(1.0, value(scrape(), SecurityModuleUnitTest.AUTH_COUNT,
            SecurityModuleUnitTest.mech("other")), 0);
    }

    @Test
    public void authenticationWithAHostileFailure() {
        start();
        Map<String, Object> r = authenticate("hostile", "hostileFailure", null, null, "parent");

        assertEquals("com.example.securityapp.SecurityScenarios$HostileFailure", r.get("thrown"));
        assertEquals(Boolean.TRUE, r.get("sameThrown"));
    }

    @Test
    public void authorizationWithAHostileResult() {
        start();
        Map<String, Object> r = authorize("authorize", "hostile", "alice", "parent");

        assertEquals(Boolean.TRUE, r.get("result"));
        assertNull(r.get("thrown"));
        List<String> lines = scrape();
        for (String d : new String[] {"granted", "denied", "abstain", "error"}) {
            assertEquals(d, 0.0, value(lines, SecurityModuleUnitTest.DECISIONS, SecurityModuleUnitTest.decision(d)),
                0);
        }
        assertNull(attr(onlySpan("http"), "security.authorization.decision"));
    }

    @Test
    public void tokenValidationWithAHostileException() {
        start();
        Map<String, Object> r = validate("jwt", "hostile", "tok", "parent,nested");

        assertEquals(Boolean.TRUE, r.get("sameThrown"));
        // the tracer's own exception record of the Span reads getMessage(), so the Span is not asserted here
        assertEquals(1.0, value(scrape(), SecurityModuleUnitTest.TOKEN_COUNT, SecurityModuleUnitTest.tokenType("jwt"),
            SecurityModuleUnitTest.errorType("com.example.securityapp.SecurityScenarios$HostileJwtException")), 0);
    }

    /**
     * The engine guards every processor, so a processor of a Probe that throws is counted in the faults of its
     * Module and the call stays unchanged. The Probes here are built on a context whose {@code Dyn} throws, in a
     * Module of the agent other than {@code security}, because the processors never throw on real objects.
     */
    @Test
    public void aProcessorThatThrowsIsCountedInTheFaultsOfItsModule() {
        modules = new String[] {"http", "test/http-ext", "metrics"};
        start();
        ModuleSlot host = slot("http");
        ModuleContext ctx = withThrowingDyn(host.context());
        SecurityProbes probes = new SecurityProbes(ctx, SecurityProbes.MECHANISMS);
        Spy spy = ctx.spy();
        probes.group().add(probes.authorization(
            spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, SecurityModule.AUTHORIZATION_MANAGER, "check", null,
                SecurityModule.SUPPLIER, null)));
        long before = host.faults().errors();

        Map<String, Object> r = authorize("check", "granted", "alice", "parent");

        assertEquals(Boolean.TRUE, r.get("result"));
        assertNull(r.get("thrown"));
        assertTrue("faults of http: " + host.faults().errors(), host.faults().errors() > before);
    }

    /**
     * The four Probes of federated authentication, built as above on a {@code Dyn} and on Span attributes that throw:
     * each call returns its result or throws its very exception.
     */
    @Test
    public void throwingProcessorsOfTheFederationProbesLeaveTheCallsUnchanged() {
        modules = new String[] {"http", "test/http-ext", "metrics"};
        start();
        ModuleSlot host = slot("http");
        ModuleContext ctx = withThrowingDyn(host.context());
        SecurityProbes probes = new SecurityProbes(ctx, SecurityProbes.MECHANISMS);
        HttpModule http = f.module(HttpModule.class);
        Spy spy = ctx.spy();
        probes.group().add(
            probes.tokenClient(http, any(spy, SecurityModule.TOKEN_CLIENT, "getTokenResponse")),
            probes.casValidate(http, any(spy, SecurityModule.CAS_VALIDATOR, "validate")),
            probes.token("SECURITY_KERBEROS_VALIDATE", any(spy, SecurityModule.KERBEROS_VALIDATOR, "validateTicket"),
                "kerberos", SecurityModule.BAD_CREDENTIALS),
            probes.webauthnRegister(any(spy, SecurityModule.RELYING_PARTY, "registerCredential")));

        assertFaulty(host, "tokenRequest", "http://idp.test/token", 200, null, null, "x", "");
        assertFaulty(host, "tokenRequest", "http://idp.test/token", 200, "oauth2", "invalid_client", "x", "");
        assertFaulty(host, "casValidate", "http://cas.test/cas", null, "ST-1", "");
        assertFaulty(host, "casValidate", "http://cas.test/cas", "refused", "ST-1", "");
        assertFaulty(host, "kerberosValidate", null, "t", "parent");
        assertFaulty(host, "kerberosValidate", "bad", "t", "parent");
        assertFaulty(host, "webauthnRegister", null, "x", "parent");
        assertFaulty(host, "webauthnRegister", "other", "x", "parent");
    }

    private static SpyMatcher any(Spy spy, String iface, String method) {
        return spy.byAnyInterfaceAndMethod(iface, method);
    }

    @SuppressWarnings("unchecked")
    private void assertFaulty(ModuleSlot host, String entry, Object... args) {
        long before = host.faults().errors();
        Map<String, Object> r = (Map<String, Object>) app.call(SecurityFederationUnitTest.FED, entry, args);

        String what = entry + Arrays.asList(args);
        assertEquals(what, Boolean.TRUE, r.get("thrown") == null ? r.get("result") : r.get("sameThrown"));
        assertTrue(what + ": no fault", host.faults().errors() > before);
    }

    private ModuleSlot slot(String id) {
        for (ModuleSlot s : f.slots()) {
            if (id.equals(s.id())) {
                return s;
            }
        }
        throw new AssertionError("no Module " + id + " in " + f.createdModules());
    }

    /** @return the context, but for a {@code Dyn} whose every call throws and Span attributes whose processors throw */
    private static ModuleContext withThrowingDyn(final ModuleContext real) {
        final Dyn dyn = (Dyn) Proxy.newProxyInstance(Dyn.class.getClassLoader(), new Class<?>[] {Dyn.class},
            (proxy, m, args) -> {
                throw new IllegalStateException("injected fault: Dyn." + m.getName());
            });
        final Tracer tracer = (Tracer) Proxy.newProxyInstance(Tracer.class.getClassLoader(),
            new Class<?>[] {Tracer.class}, (proxy, m, args) -> (SpyProcessor) rec -> {
                throw new IllegalStateException("injected fault: Tracer." + m.getName());
            });
        return (ModuleContext) Proxy.newProxyInstance(ModuleContext.class.getClassLoader(),
            new Class<?>[] {ModuleContext.class}, (proxy, m, args) -> {
                if ("dyn".equals(m.getName())) {
                    return dyn;
                }
                if ("tracer".equals(m.getName())) {
                    return tracer;
                }
                try {
                    return m.invoke(real, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
    }
}
