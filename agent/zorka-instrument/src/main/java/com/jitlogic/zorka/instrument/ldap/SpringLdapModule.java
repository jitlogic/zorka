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
package com.jitlogic.zorka.instrument.ldap;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

import javax.naming.Name;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Spring LDAP tracing (Module {@code ldap/spring}), Probe Group {@code ldap}: every {@code LdapOperations} method on
 * any implementation ({@code LdapTemplate}, {@code SpringSecurityLdapTemplate}, …) is a {@code db} Span named after
 * the method, and {@code ContextSource.getContext(principal, credentials)} is a {@code bind}.
 *
 * <ul>
 * <li>{@code SPRING_LDAP_SEARCH}, {@code SPRING_LDAP_SEARCH_VOID}: {@code search}/{@code searchForObject} with
 * {@code (String|Name, String, …)} and {@code find(Name, Filter, …)}; read arguments 1 and 2 (base and filter).</li>
 * <li>{@code SPRING_LDAP_OP}, {@code SPRING_LDAP_OP_VOID}: every other {@code LdapOperations} method, matched by
 * name, and the {@code search}, {@code searchForObject} and {@code find} forms that start with an {@code LdapQuery}
 * or a {@code SearchExecutor}; read argument 1 only (an {@code LdapQuery} gives base and filter).</li>
 * <li>{@code SPRING_LDAP_BIND}: {@code ContextSource.getContext(String, String)}; reads no argument.</li>
 * </ul>
 *
 * <p>The operation definitions have disjoint matchers: a definition fetching argument 2 must not match a method
 * with one argument, and one fetching the return value ({@code SPRING_LDAP_SEARCH}, {@code SPRING_LDAP_OP}) must
 * not match a {@code void} method, so each comes in a value and a {@code _VOID} form, told apart by return type. Base and filter are recorded for the search family only ({@link #SEARCH_FAMILY}), the
 * filter sanitised; DNs of other operations, entities and credentials are never read. A search returning a
 * {@code List} records its size; {@code authenticate} returning {@code false} is a failed bind.</p>
 */
public class SpringLdapModule extends AgentModule {

    private static final String OPS = "org.springframework.ldap.core.LdapOperations";

    /** Operations whose base and filter are recorded and whose {@code List} result is counted. */
    static final Set<String> SEARCH_FAMILY = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "search", "searchForObject", "searchForContext", "searchForStream", "find", "findOne", "findAll",
        "findForStream")));

    /** {@code LdapOperations} methods without a filter-string form, matched by name in {@code SPRING_LDAP_OP}. */
    private static final String OTHER_OPS = "~(authenticate|lookup|lookupContext|list|listBindings|bind|unbind"
        + "|rebind|rename|modifyAttributes|searchForContext|searchForStream|findOne|findForStream|findAll|findByDn"
        + "|create|update|delete|executeReadOnly|executeReadWrite)";

    private static final String QUERY = "org.springframework.ldap.query.LdapQuery";

    /**
     * Return types of the {@code LdapOperations} methods that return a value (3.0 to 4.2, erased). The return value
     * is fetched only from these: a definition that fetches it must match no {@code void} method.
     */
    private static final String[] VALUE_TYPES = {"java.util.List", "java.lang.Object", "boolean",
        "org.springframework.ldap.core.DirContextOperations", "java.util.stream.Stream"};

    public SpringLdapModule(ModuleContext ctx) {
        super(ctx);
        LdapProbes ldap = new LdapProbes(ctx);
        Spy spy = ctx.spy();
        boolean trace = ldap.trace();
        SpyProcessor op = spy.get("DB_OP", ".CTX", "methodName");

        ZabbixModule.tagMetadata(ctx, "LDAP");

        SpyProcessor searchArgs = trace
            ? spy.subchain(filterArgs(spy.get("FILTER", "ARG2", "encode")), ldap.searchAttrs()) : null;
        SpyProcessor opArgs = trace ? spy.subchain(queryArgs(spy.get("BASE", "ARG1", "base"),
            spy.get("FILTER", "ARG1", "filter", "encode")), ldap.searchAttrs()) : null;
        String[] value = VALUE_TYPES;
        String[] none = {"void"};

        ldap.group().add(
            ldap.instrument("SPRING_LDAP_SEARCH")
                .onEnter(spy.fetchArg("ARG1", 1), spy.fetchArg("ARG2", 2), ldap.begin(op), searchArgs)
                .onReturn(spy.fetchRetVal("RET"), returned(ldap), ldap.returned())
                .onError(spy.fetchError("ERR"), ldap.error())
                .onSubmit(ldap.stats())
                .include(concat(
                    matchers(spy, OPS, "search", new String[]{"java.util.List"}, "String", "String"),
                    matchers(spy, OPS, "search", new String[]{"java.util.List"}, "javax.naming.Name", "String"),
                    matchers(spy, OPS, "searchForObject", new String[]{"java.lang.Object"}, "String", "String"),
                    matchers(spy, OPS, "searchForObject", new String[]{"java.lang.Object"}, "javax.naming.Name",
                        "String"),
                    matchers(spy, OPS, "find", new String[]{"java.util.List"}, "javax.naming.Name",
                        "org.springframework.ldap.filter.Filter"))),
            ldap.instrument("SPRING_LDAP_SEARCH_VOID")
                .onEnter(spy.fetchArg("ARG1", 1), spy.fetchArg("ARG2", 2), ldap.begin(op), searchArgs)
                .onError(spy.fetchError("ERR"), ldap.error())
                .onSubmit(ldap.stats())
                .include(concat(
                    matchers(spy, OPS, "search", none, "String", "String"),
                    matchers(spy, OPS, "search", none, "javax.naming.Name", "String"))),
            ldap.instrument("SPRING_LDAP_OP")
                .onEnter(spy.fetchArg("ARG1", 1), ldap.begin(op), opArgs)
                .onReturn(spy.fetchRetVal("RET"), returned(ldap), ldap.returned())
                .onError(spy.fetchError("ERR"), ldap.error())
                .onSubmit(ldap.stats())
                .include(concat(
                    matchers(spy, OPS, OTHER_OPS, value),
                    matchers(spy, OPS, "search", new String[]{"java.util.List"}, QUERY),
                    matchers(spy, OPS, "searchForObject", new String[]{"java.lang.Object"}, QUERY),
                    matchers(spy, OPS, "find", new String[]{"java.util.List"}, QUERY))),
            ldap.instrument("SPRING_LDAP_OP_VOID")
                .onEnter(spy.fetchArg("ARG1", 1), ldap.begin(op), opArgs)
                .onError(spy.fetchError("ERR"), ldap.error())
                .onSubmit(ldap.stats())
                .include(concat(
                    matchers(spy, OPS, OTHER_OPS, none),
                    matchers(spy, OPS, "search", none, QUERY),
                    matchers(spy, OPS, "search", none, "org.springframework.ldap.core.SearchExecutor"))),
            ldap.instrument("SPRING_LDAP_BIND")
                .onEnter(ldap.begin("bind"))
                .onError(spy.fetchError("ERR"), ldap.error())
                .onSubmit(ldap.stats())
                .include(spy.byAnyInterfaceAndMethod(0, "org.springframework.ldap.core.ContextSource", "getContext",
                    null, "String", "String")));
    }

    /** One matcher of {@code iface}'s implementations per return type. */
    private static SpyMatcher[] matchers(Spy spy, String iface, String method, String[] retTypes, String... args) {
        SpyMatcher[] ret = new SpyMatcher[retTypes.length];
        for (int i = 0; i < retTypes.length; i++) {
            ret[i] = spy.byAnyInterfaceAndMethod(0, iface, method, retTypes[i], args);
        }
        return ret;
    }

    private static SpyMatcher[] concat(SpyMatcher[]... parts) {
        List<SpyMatcher> ret = new ArrayList<SpyMatcher>();
        for (SpyMatcher[] p : parts) {
            ret.addAll(Arrays.asList(p));
        }
        return ret.toArray(new SpyMatcher[0]);
    }

    /**
     * {@code (String|Name base, String|Filter filter, …)}: {@code BASE} is argument 1, {@code FILTER} argument 2
     * when a {@code String}, else its {@code encode()} (through {@code encode}).
     */
    static SpyProcessor filterArgs(final SpyProcessor encode) {
        return rec -> {
            Object base = rec.get("ARG1");
            if (base instanceof String || base instanceof Name) {
                rec.put("BASE", base);
            }
            Object filter = rec.get("ARG2");
            if (filter instanceof String) {
                rec.put("FILTER", filter);
            } else if (filter != null) {
                encode.process(rec);
            }
            return rec;
        };
    }

    /**
     * For the search family only: argument 1 is the base when a {@code String} or {@code Name}; any other object
     * but a {@code Class} is taken as an {@code LdapQuery} and read through {@code base} and {@code filter}
     * (its {@code base()} and {@code filter().encode()}).
     */
    static SpyProcessor queryArgs(final SpyProcessor base, final SpyProcessor filter) {
        return rec -> {
            if (!SEARCH_FAMILY.contains(rec.get("DB_OP"))) {
                return rec;
            }
            Object arg = rec.get("ARG1");
            if (arg instanceof String || arg instanceof Name) {
                rec.put("BASE", arg);
            } else if (arg != null && !(arg instanceof Class)) {
                base.process(rec);
                filter.process(rec);
            }
            return rec;
        };
    }

    /** {@code ROWS} for a search returning a {@code List}; {@code authenticate} returning false is a failed bind. */
    static SpyProcessor returned(final LdapProbes ldap) {
        return rec -> {
            Object op = rec.get("DB_OP");
            Object ret = rec.get("RET");
            if (ret instanceof List && SEARCH_FAMILY.contains(op)) {
                Integer rows = sizeOf((List<?>) ret);
                if (rows != null) {
                    rec.put("ROWS", rows);
                }
            } else if (Boolean.FALSE.equals(ret) && "authenticate".equals(op)) {
                ldap.failedBind(rec);
            }
            return rec;
        };
    }

    /** @return the size of a result, or null when {@code size()} throws (a fault of the application object) */
    static Integer sizeOf(List<?> list) {
        try {
            return list.size();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
