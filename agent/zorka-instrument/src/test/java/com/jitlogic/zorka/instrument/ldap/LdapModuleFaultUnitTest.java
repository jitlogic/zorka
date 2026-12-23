package com.jitlogic.zorka.instrument.ldap;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.instrument.ldap.fake.FakeLdapQuery;
import com.jitlogic.zorka.instrument.libs.UnboundidModuleUnitTest;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import org.junit.After;
import org.junit.Test;

import javax.naming.CompositeName;
import javax.naming.directory.SearchControls;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;

/**
 * Faults of the LDAP Modules, through the engine ({@link NestedCalls} runs the real {@code DispatchingSubmitter}).
 *
 * <ul>
 * <li>A processor that throws is counted in the faults of its own Module, and the call and the rest of its chain
 * stay as they are: the Probes are built again on a context whose {@code Tracer} throws in {@code newAttr} for one
 * attribute name.</li>
 * <li>An application object that throws (a {@code toString()} of a base or filter, a {@code size()} of a result, a
 * {@code Map.get} of the JNDI environment) adds no fault of the Module: the call returns its result and the
 * attributes that do not depend on that object are recorded.</li>
 * </ul>
 */
public class LdapModuleFaultUnitTest {

    private static final String TEMPLATE = "org.springframework.ldap.core.LdapTemplate";
    private static final String INITIAL_DIR_CONTEXT = "javax.naming.directory.InitialDirContext";
    private static final String CONNECTION = "com.unboundid.ldap.sdk.LDAPConnection";

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture start(String... modules) {
        fixture = InstrumentFixture.builder().tracer(true).modules(modules).start();
        return fixture;
    }

    private ModuleSlot slot(String id) {
        for (ModuleSlot s : fixture.slots()) {
            if (id.equals(s.id())) {
                return s;
            }
        }
        throw new AssertionError("no Module " + id + " in " + fixture.createdModules());
    }

    private static NestedCalls.Span onlySpan(NestedCalls calls) {
        assertEquals(calls.spans().toString(), 1, calls.spans().size());
        return calls.spans().get(0);
    }

    /** A {@code Name} whose {@code toString()} throws: an application object that is not the agent's. */
    public static class HostileName extends CompositeName {
        private static final long serialVersionUID = 1L;

        public HostileName(String name) throws Exception {
            super(name);
        }

        @Override
        public String toString() {
            throw new IllegalStateException("injected fault: base toString");
        }
    }

    /** A filter object whose {@code encode()} and {@code toString()} throw. */
    public static class HostileFilter {
        public String encode() {
            throw new IllegalStateException("injected fault: filter encode");
        }

        @Override
        public String toString() {
            throw new IllegalStateException("injected fault: filter toString");
        }
    }

    /** A result whose {@code size()} throws. */
    public static class HostileList extends ArrayList<Object> {
        private static final long serialVersionUID = 1L;

        @Override
        public int size() {
            throw new IllegalStateException("injected fault: result size");
        }
    }

    /** An Unboundid search request whose filter object throws in {@code toString()}. */
    public static class HostileSearchRequest {
        public String getBaseDN() {
            return "dc=zorka,dc=test";
        }

        public HostileFilter getFilter() {
            return new HostileFilter();
        }
    }

    /**
     * @return the context of {@code real}, whose {@code Tracer} throws in {@code newAttr} when the attribute is
     *         {@code attr}; every other call goes to the real objects
     */
    private static ModuleContext withThrowingAttr(final ModuleContext real, final String attr) {
        final Tracer tracer = (Tracer) Proxy.newProxyInstance(Tracer.class.getClassLoader(),
            new Class<?>[]{Tracer.class}, (proxy, m, args) -> {
                if ("newAttr".equals(m.getName()) && attr.equals(args[0])) {
                    throw new IllegalStateException("injected fault: Tracer.newAttr " + attr);
                }
                return delegate(real.tracer(), m, args);
            });
        return (ModuleContext) Proxy.newProxyInstance(ModuleContext.class.getClassLoader(),
            new Class<?>[]{ModuleContext.class}, (proxy, m, args) -> "tracer".equals(m.getName())
                ? tracer : delegate(real, m, args));
    }

    private static Object delegate(Object target, Method m, Object[] args) throws Throwable {
        try {
            return m.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    // --- a processor that throws is counted, and the call is unchanged ------------------------------------------

    @Test
    public void aThrowingProcessorOfLdapSearchIsCountedInTheFaultsOfItsModule() throws Throwable {
        start("ldap");
        ModuleSlot host = slot("ldap");
        new LdapModule(withThrowingAttr(host.context(), "db.query.text"));
        NestedCalls calls = new NestedCalls(fixture);
        long before = host.faults().errors();

        Object ret = calls.call("LDAP_SEARCH", INITIAL_DIR_CONTEXT, "search",
            new Object[]{null, "ou=people,dc=zorka,dc=test", "(uid=jdoe)", new SearchControls()}, () -> "found");

        assertEquals("found", ret);
        assertEquals(before + 1, host.faults().errors());
        NestedCalls.Span span = onlySpan(calls);
        assertEquals("ou=people,dc=zorka,dc=test", span.attrs.get("ldap.base_dn"));
        assertFalse(span.attrs.containsKey("db.query.text"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,search]"));
    }

    @Test
    public void aThrowingProcessorOfSpringLdapSearchIsCountedAndTheRestOfTheChainRuns() throws Throwable {
        start("ldap", "ldap/spring");
        ModuleSlot host = slot("ldap/spring");
        new SpringLdapModule(withThrowingAttr(host.context(), "db.query.text"));
        NestedCalls calls = new NestedCalls(fixture);
        long before = host.faults().errors();
        List<Object> found = Arrays.<Object>asList("a", "b");

        Object ret = calls.call("SPRING_LDAP_SEARCH", TEMPLATE, "search",
            new Object[]{null, "ou=people,dc=zorka,dc=test", "(uid=jdoe)", null}, () -> found);

        assertSame(found, ret);
        assertEquals(before + 1, host.faults().errors());
        NestedCalls.Span span = onlySpan(calls);
        assertEquals("ou=people,dc=zorka,dc=test", span.attrs.get("ldap.base_dn"));
        assertFalse(span.attrs.containsKey("db.query.text"));
        assertEquals(2L, span.attrs.get("db.response.returned_rows"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,search]"));
    }

    // --- application objects that throw add no fault ------------------------------------------------------------

    @Test
    public void aHostileBaseAddsNoFaultOnLdapSearch() throws Throwable {
        start("ldap");
        ModuleSlot host = slot("ldap");
        NestedCalls calls = new NestedCalls(fixture);
        long before = host.faults().errors();

        Object ret = calls.call("LDAP_SEARCH", INITIAL_DIR_CONTEXT, "search",
            new Object[]{null, new HostileName("ou=people"), "(uid=jdoe)", new SearchControls()}, () -> "found");

        assertEquals("found", ret);
        assertEquals(before, host.faults().errors());
        NestedCalls.Span span = onlySpan(calls);
        assertFalse(span.attrs.containsKey("ldap.base_dn"));
        assertEquals("(uid=?)", span.attrs.get("db.query.text"));
    }

    @Test
    public void aHostileBaseAddsNoFaultOnSpringSearch() throws Throwable {
        start("ldap", "ldap/spring");
        ModuleSlot host = slot("ldap/spring");
        NestedCalls calls = new NestedCalls(fixture);
        long before = host.faults().errors();
        List<Object> found = new ArrayList<Object>();

        Object ret = calls.call("SPRING_LDAP_SEARCH", TEMPLATE, "search",
            new Object[]{null, new HostileName("ou=people"), "(uid=jdoe)", 2, null}, () -> found);

        assertSame(found, ret);
        assertEquals(before, host.faults().errors());
        NestedCalls.Span span = onlySpan(calls);
        assertFalse(span.attrs.containsKey("ldap.base_dn"));
        assertEquals("(uid=?)", span.attrs.get("db.query.text"));
        assertEquals(0L, span.attrs.get("db.response.returned_rows"));
    }

    @Test
    public void aHostileBaseOfAQueryAddsNoFaultAndKeepsItsFilter() throws Throwable {
        start("ldap", "ldap/spring");
        ModuleSlot host = slot("ldap/spring");
        NestedCalls calls = new NestedCalls(fixture);
        long before = host.faults().errors();
        List<Object> found = new ArrayList<Object>();

        Object ret = calls.call("SPRING_LDAP_OP", TEMPLATE, "search",
            new Object[]{null, new FakeLdapQuery(new HostileName("ou=people"), "(uid=jdoe)")}, () -> found);

        assertSame(found, ret);
        assertEquals(before, host.faults().errors());
        NestedCalls.Span span = onlySpan(calls);
        assertFalse(span.attrs.containsKey("ldap.base_dn"));
        assertEquals("(uid=?)", span.attrs.get("db.query.text"));
    }

    @Test
    public void aHostileFilterObjectAddsNoFaultOnSpringFind() throws Throwable {
        start("ldap", "ldap/spring");
        ModuleSlot host = slot("ldap/spring");
        NestedCalls calls = new NestedCalls(fixture);
        long before = host.faults().errors();
        List<Object> found = new ArrayList<Object>();

        Object ret = calls.call("SPRING_LDAP_SEARCH", TEMPLATE, "find",
            new Object[]{null, new CompositeName("ou=people"), new HostileFilter(), null}, () -> found);

        assertSame(found, ret);
        assertEquals(before, host.faults().errors());
        NestedCalls.Span span = onlySpan(calls);
        assertEquals("ou=people", span.attrs.get("ldap.base_dn"));
        assertFalse(span.attrs.containsKey("db.query.text"));
    }

    @Test
    public void aHostileResultAddsNoFaultOnSpringSearch() throws Throwable {
        start("ldap", "ldap/spring");
        ModuleSlot host = slot("ldap/spring");
        NestedCalls calls = new NestedCalls(fixture);
        long before = host.faults().errors();
        HostileList found = new HostileList();

        Object ret = calls.call("SPRING_LDAP_SEARCH", TEMPLATE, "search",
            new Object[]{null, "ou=people", "(uid=jdoe)", null}, () -> found);

        assertSame(found, ret);
        assertEquals(before, host.faults().errors());
        NestedCalls.Span span = onlySpan(calls);
        assertEquals("ou=people", span.attrs.get("ldap.base_dn"));
        assertEquals("(uid=?)", span.attrs.get("db.query.text"));
        assertFalse(span.attrs.containsKey("db.response.returned_rows"));
    }

    @Test
    public void aHostileFilterAddsNoFaultOnUnboundidSearch() throws Throwable {
        start("ldap", "libs/unboundid");
        ModuleSlot host = slot("libs/unboundid");
        NestedCalls calls = new NestedCalls(fixture);
        long before = host.faults().errors();

        UnboundidModuleUnitTest.FakeSearchResult result = new UnboundidModuleUnitTest.FakeSearchResult();

        Object ret = calls.call("UNBOUNDID_SEARCH", CONNECTION, "search",
            new Object[]{new UnboundidModuleUnitTest.FakeConnection(), new HostileSearchRequest()}, () -> result);

        assertSame(result, ret);
        assertEquals(before, host.faults().errors());
        NestedCalls.Span span = onlySpan(calls);
        assertEquals("dc=zorka,dc=test", span.attrs.get("ldap.base_dn"));
        assertFalse(span.attrs.containsKey("db.query.text"));
    }
}
