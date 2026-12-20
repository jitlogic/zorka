package com.jitlogic.zorka.instrument.ldap;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.instrument.ldap.fake.FakeFilter;
import com.jitlogic.zorka.instrument.ldap.fake.FakeLdapQuery;
import com.jitlogic.zorka.instrument.ldap.fake.FakeSpringAuthException;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import org.junit.After;
import org.junit.Test;
import org.springframework.ldap.AuthenticationException;

import javax.naming.CompositeName;
import javax.naming.Context;
import javax.naming.directory.SearchControls;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/**
 * {@code ldap/spring}: {@code SPRING_LDAP_SEARCH}, {@code SPRING_LDAP_OP}, {@code SPRING_LDAP_BIND} with duck-typed
 * Spring LDAP fakes, and their composition with the JNDI Probes through the guard {@code ldap}.
 */
public class SpringLdapModuleUnitTest {

    private static final String SECRET = "s3cr3t-Pa55";
    private static final String TEMPLATE = "org.springframework.ldap.core.LdapTemplate";
    private static final String CONTEXT_SOURCE = "org.springframework.ldap.core.support.LdapContextSource";

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture fixture() {
        if (fixture == null) {
            fixture = InstrumentFixture.builder().tracer(true).modules("ldap", "ldap/spring").start();
        }
        return fixture;
    }

    /** Runs a definition's chains on a record of the given method of {@code LdapTemplate}. */
    private Map<String, Object> run(String sdef, String method, Throwable error, Object... fields) {
        SpyDefinition def = fixture().sdefs().get(sdef);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(".CTX", new SpyContext(def, TEMPLATE, method, "()V", 1));
        for (int i = 0; i < fields.length; i += 2) {
            rec.put((String) fields[i], fields[i + 1]);
        }
        rec.put("T", 2000000L);
        Map<String, Object> r = error != null
            ? fixture.run(sdef, with(rec, "ERR", error), Spy.ON_ENTER, Spy.ON_ERROR, Spy.ON_SUBMIT)
            : fixture.run(sdef, rec, Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
        assertNoSecrets(fixture.traceAttrs());
        return r;
    }

    private static Map<String, Object> with(Map<String, Object> rec, String k, Object v) {
        rec.put(k, v);
        return rec;
    }

    /** (d): no bind DN, non-search DN or password in any attribute. */
    private static void assertNoSecrets(Map<String, Object> attrs) {
        for (Map.Entry<String, Object> e : attrs.entrySet()) {
            String v = String.valueOf(e.getValue());
            assertFalse(e.getKey() + "=" + v, v.contains(SECRET));
            assertFalse(e.getKey() + "=" + v, v.contains("jdoe"));
        }
        assertFalse(attrs.containsKey("ldap.bind_dn"));
    }

    /**
     * (a): {@code LdapTemplate.search} → {@code ContextSource.getContext} → JNDI connect → JNDI search is one
     * {@code db} Span of the template call.
     */
    @Test
    public void templateSearchOverJndiIsOneSpan() throws Throwable {
        final NestedCalls calls = new NestedCalls(fixture());
        final Hashtable<String, Object> env = new Hashtable<String, Object>();
        env.put(Context.PROVIDER_URL, "ldap://localhost:33389");
        env.put(Context.SECURITY_PRINCIPAL, "uid=jdoe,ou=people,dc=zorka,dc=test");
        env.put(Context.SECURITY_CREDENTIALS, SECRET);
        final CompositeName base = new CompositeName("ou=people,dc=zorka,dc=test");

        Object ret = calls.call("SPRING_LDAP_SEARCH", TEMPLATE, "search",
            new Object[]{null, "ou=people,dc=zorka,dc=test", "(&(objectClass=person)(uid=jdoe))", null},
            () -> {
                calls.call("SPRING_LDAP_BIND", CONTEXT_SOURCE, "getContext",
                    new Object[]{null, "uid=jdoe,ou=people,dc=zorka,dc=test", SECRET},
                    () -> calls.call("LDAP_BIND", "com.sun.jndi.ldap.LdapCtxFactory", "getInitialContext",
                        new Object[]{null, env}, null));
                calls.call("LDAP_SEARCH", "javax.naming.directory.InitialDirContext", "search",
                    new Object[]{null, base, "(&(objectClass=person)(uid=jdoe))", new SearchControls()}, null);
                return Arrays.asList("a", "b");
            });

        assertEquals(2, ((List<?>) ret).size());
        assertEquals(calls.spans().toString(), 1, calls.spans().size());
        NestedCalls.Span span = calls.spans().get(0);
        assertEquals("SPRING_LDAP_SEARCH", span.sdef);
        assertEquals("db", span.type);
        assertEquals("ldap", span.attrs.get("db.system.name"));
        assertEquals("search", span.attrs.get("db.operation.name"));
        assertEquals("(&(objectClass=?)(uid=?))", span.attrs.get("db.query.text"));
        assertEquals("ou=people,dc=zorka,dc=test", span.attrs.get("ldap.base_dn"));
        assertEquals(2L, span.attrs.get("db.response.returned_rows"));
        assertNull(span.attrs.get("server.address"));
        assertNoSecrets(span.attrs);
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap]"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,search]"));
    }

    /** (b): {@code authenticate} returning false is a failed bind without an exception. */
    @Test
    public void authenticateFalseIsInvalidCredentials() {
        Map<String, Object> r = run("SPRING_LDAP_OP", "authenticate", null,
            "ARG1", "ou=people,dc=zorka,dc=test", "RET", Boolean.FALSE);

        assertEquals(LdapProbes.INVALID_CREDENTIALS, r.get(Spy.ERROR_TYPE));
        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("authenticate", a.get("db.operation.name"));
        assertEquals(LdapProbes.INVALID_CREDENTIALS, a.get("error.type"));
        assertFalse("not a search: no base", a.containsKey("ldap.base_dn"));
        assertFalse(a.containsKey("db.query.text"));
        assertEquals(1L, fixture.zabbix("db.client.errors[ldap,,authenticate]"));
    }

    @Test
    public void authenticateTrueIsNoError() {
        Map<String, Object> r = run("SPRING_LDAP_OP", "authenticate", null,
            "ARG1", "ou=people,dc=zorka,dc=test", "RET", Boolean.TRUE);

        assertNull(r.get(Spy.ERROR_TYPE));
        assertFalse(fixture.traceAttrs().containsKey("error.type"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,authenticate]"));
        assertEquals(0L, fixture.zabbix("db.client.errors[ldap,,authenticate]"));
    }

    /** (b): Spring's {@code AuthenticationException} (and its subclasses, by name) is {@code invalid_credentials}. */
    @Test
    public void springAuthenticationExceptionIsInvalidCredentials() {
        Map<String, Object> r = run("SPRING_LDAP_BIND", "getContext", new AuthenticationException("49"));
        assertEquals(LdapProbes.INVALID_CREDENTIALS, r.get(Spy.ERROR_TYPE));
        assertEquals("bind", fixture.traceAttrs().get("db.operation.name"));
        assertEquals(LdapProbes.INVALID_CREDENTIALS, fixture.traceAttrs().get("error.type"));

        r = run("SPRING_LDAP_OP", "lookup", new FakeSpringAuthException("49"), "ARG1", "uid=jdoe,dc=zorka,dc=test");
        assertEquals(LdapProbes.INVALID_CREDENTIALS, r.get(Spy.ERROR_TYPE));
        assertEquals(1L, fixture.zabbix("db.client.errors[ldap,,bind]"));
        assertEquals(1L, fixture.zabbix("db.client.errors[ldap,,lookup]"));
    }

    @Test
    public void otherExceptionIsItsClassName() {
        Map<String, Object> r = run("SPRING_LDAP_OP", "lookup", new IllegalStateException("x"),
            "ARG1", "uid=jdoe,dc=zorka,dc=test");
        assertEquals("java.lang.IllegalStateException", r.get(Spy.ERROR_TYPE));
    }

    @Test
    public void queryFormsRecordBaseFilterAndRows() throws Exception {
        run("SPRING_LDAP_OP", "search", null,
            "ARG1", new FakeLdapQuery(new CompositeName("ou=people"), "(&(uid=jdoe)(objectClass=person))"),
            "RET", Arrays.asList(1, 2, 3));

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("search", a.get("db.operation.name"));
        assertEquals("ou=people", a.get("ldap.base_dn"));
        assertEquals("(&(uid=?)(objectClass=?))", a.get("db.query.text"));
        assertEquals(3L, a.get("db.response.returned_rows"));
    }

    @Test
    public void findWithFilterObjectRecordsEncodedFilter() throws Exception {
        run("SPRING_LDAP_SEARCH", "find", null, "ARG1", new CompositeName("ou=people"),
            "ARG2", new FakeFilter("(uid=jdoe)"), "RET", new ArrayList<Object>());

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("find", a.get("db.operation.name"));
        assertEquals("ou=people", a.get("ldap.base_dn"));
        assertEquals("(uid=?)", a.get("db.query.text"));
        assertEquals(0L, a.get("db.response.returned_rows"));
    }

    /** An application object passed to a non-search operation is never inspected. */
    public static class Entity {
        public static int reads;

        public String getBase() {
            reads++;
            return "uid=jdoe";
        }

        public Object getFilter() {
            reads++;
            return null;
        }
    }

    /** (d): DNs of lookups, modifications and entities are never recorded. */
    @Test
    public void nonSearchOperationsRecordNoDn() {
        Entity.reads = 0;
        for (String op : new String[]{"lookup", "unbind", "rename", "modifyAttributes", "findByDn"}) {
            run("SPRING_LDAP_OP", op, null, "ARG1", "uid=jdoe,ou=people,dc=zorka,dc=test");
            assertEquals(op, fixture.traceAttrs().get("db.operation.name"));
            assertFalse(op, fixture.traceAttrs().containsKey("ldap.base_dn"));
        }
        for (String op : new String[]{"create", "update", "delete"}) {
            run("SPRING_LDAP_OP", op, null, "ARG1", new Entity());
            assertFalse(op, fixture.traceAttrs().containsKey("ldap.base_dn"));
        }
        assertEquals("entity getters are not called", 0, Entity.reads);
        run("SPRING_LDAP_OP", "findAll", null, "ARG1", Entity.class, "RET", Arrays.asList(1));
        assertFalse(fixture.traceAttrs().containsKey("ldap.base_dn"));
        assertEquals(1L, fixture.traceAttrs().get("db.response.returned_rows"));
    }

    /**
     * Each {@code LdapOperations} method is matched by exactly one definition; argument 2 only where it exists, the
     * return value only of non-{@code void} methods.
     */
    @Test
    public void definitionsHaveDisjointMatchers() {
        String q = "Lorg/springframework/ldap/query/LdapQuery;";
        String[][] methods = {
            {"search", "(Ljava/lang/String;Ljava/lang/String;Lorg/springframework/ldap/core/AttributesMapper;)Ljava/util/List;", "SPRING_LDAP_SEARCH"},
            {"search", "(Ljavax/naming/Name;Ljava/lang/String;ILorg/springframework/ldap/core/ContextMapper;)Ljava/util/List;", "SPRING_LDAP_SEARCH"},
            {"searchForObject", "(Ljava/lang/String;Ljava/lang/String;Lorg/springframework/ldap/core/ContextMapper;)Ljava/lang/Object;", "SPRING_LDAP_SEARCH"},
            {"find", "(Ljavax/naming/Name;Lorg/springframework/ldap/filter/Filter;Ljavax/naming/directory/SearchControls;Ljava/lang/Class;)Ljava/util/List;", "SPRING_LDAP_SEARCH"},
            {"search", "(" + q + "Lorg/springframework/ldap/core/ContextMapper;)Ljava/util/List;", "SPRING_LDAP_OP"},
            {"search", "(Lorg/springframework/ldap/core/SearchExecutor;Lorg/springframework/ldap/core/NameClassPairCallbackHandler;)V", "SPRING_LDAP_OP_VOID"},
            {"search", "(Ljava/lang/String;Ljava/lang/String;Lorg/springframework/ldap/core/NameClassPairCallbackHandler;)V", "SPRING_LDAP_SEARCH_VOID"},
            {"search", "(Ljavax/naming/Name;Ljava/lang/String;IZLorg/springframework/ldap/core/NameClassPairCallbackHandler;)V", "SPRING_LDAP_SEARCH_VOID"},
            {"search", "(" + q + "Lorg/springframework/ldap/core/NameClassPairCallbackHandler;)V", "SPRING_LDAP_OP_VOID"},
            {"rebind", "(Ljava/lang/String;Ljava/lang/Object;Ljavax/naming/directory/Attributes;)V", "SPRING_LDAP_OP_VOID"},
            {"list", "(Ljava/lang/String;)Ljava/util/List;", "SPRING_LDAP_OP"},
            {"list", "(Ljava/lang/String;Lorg/springframework/ldap/core/NameClassPairCallbackHandler;)V", "SPRING_LDAP_OP_VOID"},
            {"lookupContext", "(Ljava/lang/String;)Lorg/springframework/ldap/core/DirContextOperations;", "SPRING_LDAP_OP"},
            {"findForStream", "(" + q + "Ljava/lang/Class;)Ljava/util/stream/Stream;", "SPRING_LDAP_OP"},
            {"searchForObject", "(" + q + "Lorg/springframework/ldap/core/ContextMapper;)Ljava/lang/Object;", "SPRING_LDAP_OP"},
            {"find", "(" + q + "Ljava/lang/Class;)Ljava/util/List;", "SPRING_LDAP_OP"},
            {"searchForContext", "(" + q + ")Lorg/springframework/ldap/core/DirContextOperations;", "SPRING_LDAP_OP"},
            {"searchForStream", "(" + q + "Lorg/springframework/ldap/core/ContextMapper;)Ljava/util/stream/Stream;", "SPRING_LDAP_OP"},
            {"authenticate", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z", "SPRING_LDAP_OP"},
            {"authenticate", "(" + q + "Ljava/lang/String;)V", "SPRING_LDAP_OP_VOID"},
            {"lookup", "(Ljava/lang/String;)Ljava/lang/Object;", "SPRING_LDAP_OP"},
            {"findAll", "(Ljava/lang/Class;)Ljava/util/List;", "SPRING_LDAP_OP"},
            {"delete", "(Ljava/lang/Object;)V", "SPRING_LDAP_OP_VOID"},
            {"executeReadOnly", "(Lorg/springframework/ldap/core/ContextExecutor;)Ljava/lang/Object;", "SPRING_LDAP_OP"},
            {"getObjectDirectoryMapper", "()Lorg/springframework/ldap/odm/core/ObjectDirectoryMapper;", null},
        };
        Map<String, SpyDefinition> sdefs = fixture().sdefs();
        for (String[] m : methods) {
            List<String> matched = new ArrayList<String>();
            for (String name : new String[]{"SPRING_LDAP_SEARCH", "SPRING_LDAP_SEARCH_VOID", "SPRING_LDAP_OP",
                "SPRING_LDAP_OP_VOID"}) {
                for (SpyMatcher sm : sdefs.get(name).getMatcherSet().getMatchers()) {
                    if (sm.getMethodPattern().matcher(m[0]).matches() && sm.getSignaturePattern().matcher(m[1]).matches()) {
                        matched.add(name);
                        break;
                    }
                }
            }
            assertEquals(m[0] + m[1], m[2] == null ? new ArrayList<String>() : Arrays.asList(m[2]), matched);
        }
    }

    @Test
    public void probesHaveGroupAndGuardLdap() {
        for (String name : new String[]{"SPRING_LDAP_SEARCH", "SPRING_LDAP_SEARCH_VOID", "SPRING_LDAP_OP",
            "SPRING_LDAP_OP_VOID", "SPRING_LDAP_BIND"}) {
            SpyDefinition sdef = fixture().sdefs().get(name);
            assertEquals(name, "ldap", sdef.getGroup());
            assertEquals(name, "ldap", sdef.getGuard());
        }
    }

    @Test
    public void bindHasNoServer() {
        run("SPRING_LDAP_BIND", "getContext", null);
        assertEquals("bind", fixture.traceAttrs().get("db.operation.name"));
        assertNull(fixture.traceAttrs().get("server.address"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,bind]"));
    }
}
