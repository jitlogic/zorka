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

import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbSystems;

import java.net.URI;
import java.util.Map;

/**
 * What the LDAP Modules ({@code ldap}, {@code ldap/spring}, {@code libs/unboundid}) build their Probes from, so
 * that all of them are alike: the Probe Group {@code ldap}, the metric {@code db.client.operation.duration}, the
 * begin chain of the {@code db} Span and the outcome processors. Every Probe made by {@link #instrument} has the
 * re-entry guard {@code ldap}: the outermost LDAP call on a thread opens the one Span and records the metric.
 *
 * <p>Record fields: {@code DB_OP} (operation), {@code FILTER} (raw filter text, sanitised here), {@code BASE}
 * (search base), {@code HOST}/{@code PORT} (server), {@code RET}, {@code ERR}, {@code RC} (LDAP result code),
 * {@code ROWS} (returned entries).</p>
 */
public final class LdapProbes {

    /** Name of the Probe Group and of the re-entry guard. */
    public static final String GROUP = "ldap";

    /** {@code error.type} of a failed bind. */
    public static final String INVALID_CREDENTIALS = "invalid_credentials";

    /** LDAP result code {@code invalidCredentials}. */
    static final int RC_INVALID_CREDENTIALS = 49;

    private static final String SPRING_AUTH_EXCEPTION = "org.springframework.ldap.AuthenticationException";

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final ProbeGroup group;
    private final DbMetrics.Operations metric;
    private final boolean trace;
    private final boolean dtrace;
    private final long traceTime;

    /**
     * Declares the group {@code ldap} and its metric, and reads the keys: {@code ldap.trace} is obsolete (one
     * warning), tracing follows {@code tracer}, {@code ldap.trace.time} (default {@code tracer.min.trace.time}).
     */
    public LdapProbes(ModuleContext ctx) {
        this.ctx = ctx;
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.group = ctx.group(GROUP);
        cfg.obsolete("ldap.trace", "use ldap.instrument");
        this.trace = tm.traceEnabled();
        this.dtrace = tm.dtraceEnabled();
        this.traceTime = cfg.longValue("ldap.trace.time", tm.minTraceTime());
        this.metric = DbMetrics.operations(group.metrics());
    }

    /** @return the Probe Group {@code ldap}, which every LDAP Module registers its Probes through */
    public ProbeGroup group() {
        return group;
    }

    /** @return a new definition with the re-entry guard {@code ldap} */
    public SpyDefinition instrument(String name) {
        return spy.instrument(name).guard(GROUP);
    }

    /** @return begins the {@code db} Span of an operation with a fixed name (use it in {@code onEnter}) */
    public SpyProcessor begin(String op) {
        return begin(spy.put("DB_OP", op));
    }

    /**
     * @param op processor that stores the operation name in {@code DB_OP}
     * @return metric labels; with tracing, the {@code db} Span with {@code db.system.name=ldap} and
     *         {@code db.operation.name}
     */
    public SpyProcessor begin(SpyProcessor op) {
        return spy.subchain(
            spy.put(DbMetrics.SYSTEM, DbSystems.LDAP), op,
            trace ? spy.subchain(
                tracer.begin(TraceTypes.DB, traceTime),
                dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                tracer.formatAttrs(ctx.agentAttrs(), "db.system.name", "ldap"),
                tracer.attr("db.operation.name", "DB_OP")
            ) : null);
    }

    /** @return with tracing, {@code ldap.base_dn} from {@code BASE} and the sanitised {@code FILTER} */
    public SpyProcessor searchAttrs() {
        if (!trace) {
            return null;
        }
        return rec -> {
            String base = baseText(rec.get("BASE"));
            if (base != null) {
                tracer.newAttr("ldap.base_dn", base);
            }
            Object filter = rec.get("FILTER");
            String text = filter instanceof String ? LdapFilters.sanitize((String) filter) : null;
            if (text != null) {
                tracer.newAttr("db.query.text", text);
            }
            return rec;
        };
    }

    /** @return {@code toString()} of a search base, or null when it throws (a fault of the application object) */
    static String baseText(Object base) {
        if (base == null) {
            return null;
        }
        try {
            return String.valueOf(base);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * @return stores {@code toString()} of field {@code src} in {@code dst} (a filter object's text); nothing when
     *         {@code src} is null or its {@code toString()} throws
     */
    public static SpyProcessor text(final String dst, final String src) {
        return rec -> {
            Object o = rec.get(src);
            if (o != null) {
                try {
                    rec.put(dst, o.toString());
                } catch (RuntimeException e) {
                    // no text
                }
            }
            return rec;
        };
    }

    /** @return with tracing, {@code server.address} and {@code server.port} from {@code HOST}, {@code PORT} */
    public SpyProcessor serverAttrs() {
        return trace ? spy.subchain(tracer.attr("server.address", "HOST"), tracer.attr("server.port", "PORT")) : null;
    }

    /**
     * @return for {@code onReturn}: {@code db.response.status_code} from {@code RC} and
     *         {@code db.response.returned_rows} from {@code ROWS}; result code 49 is a failed bind
     */
    public SpyProcessor returned() {
        return rec -> {
            Object rc = rec.get("RC");
            if (rc instanceof Number && ((Number) rc).intValue() == RC_INVALID_CREDENTIALS) {
                failedBind(rec);
            }
            if (trace) {
                if (rc instanceof Number) {
                    tracer.newAttr("db.response.status_code", String.valueOf(((Number) rc).intValue()));
                }
                Object rows = rec.get("ROWS");
                if (rows instanceof Number) {
                    tracer.newAttr("db.response.returned_rows", ((Number) rows).longValue());
                }
            }
            return rec;
        };
    }

    /**
     * @return for {@code onError}, after {@code fetchError("ERR")} (and the {@code RC} of the exception, if any):
     *         {@code ERROR_TYPE} is {@value #INVALID_CREDENTIALS} for a failed bind, else the exception class name;
     *         with tracing, the Span is submitted and marked as an error, with {@code error.type} and
     *         {@code db.response.status_code}
     */
    public SpyProcessor error() {
        return rec -> {
            Object err = rec.get("ERR");
            Object rc = rec.get("RC");
            String type;
            if (isFailedBind(err) || (rc instanceof Number && ((Number) rc).intValue() == RC_INVALID_CREDENTIALS)) {
                type = INVALID_CREDENTIALS;
            } else {
                type = err != null ? err.getClass().getName() : null;
            }
            if (type != null) {
                rec.put(Spy.ERROR_TYPE, type);
            }
            if (trace) {
                tracer.newFlags(Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK);
                if (type != null) {
                    tracer.newAttr("error.type", type);
                }
                if (rc instanceof Number) {
                    tracer.newAttr("db.response.status_code", String.valueOf(((Number) rc).intValue()));
                }
            }
            return rec;
        };
    }

    /**
     * Marks a call that returned normally as a failed bind: the record is an error with {@code ERROR_TYPE}
     * {@value #INVALID_CREDENTIALS}, and so is the Span when tracing.
     */
    void failedBind(Map<String, Object> rec) {
        rec.put(Spy.ERROR_TYPE, INVALID_CREDENTIALS);
        spy.markError(rec);
        if (trace) {
            tracer.newFlags(Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK);
            tracer.newAttr("error.type", INVALID_CREDENTIALS);
        }
    }

    /**
     * @return the metric record of a finished call (use it in {@code onSubmit}): operation from {@code DB_OP},
     *         {@code server.address} from {@code HOST} when the record has it
     */
    public SpyProcessor stats() {
        final SpyProcessor stats = metric.stats(spy, "T");
        return rec -> {
            rec.put(DbMetrics.OPERATION, rec.get("DB_OP"));
            Object host = rec.get("HOST");
            if (host != null) {
                rec.put(DbMetrics.SERVER, host);
            }
            return stats.process(rec);
        };
    }

    /** @return true when tracing is on ({@code tracer}) */
    public boolean trace() {
        return trace;
    }

    /**
     * @return true for {@code javax.naming.AuthenticationException} and for an exception whose class or a
     *         superclass is named {@code org.springframework.ldap.AuthenticationException} (by name: loads no class)
     */
    static boolean isFailedBind(Object err) {
        if (err instanceof javax.naming.AuthenticationException) {
            return true;
        }
        for (Class<?> c = err != null ? err.getClass() : null; c != null; c = c.getSuperclass()) {
            if (SPRING_AUTH_EXCEPTION.equals(c.getName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Stores the server of a JNDI environment in {@code HOST}, {@code PORT}: the first whitespace-separated URL of
     * {@code java.naming.provider.url}, port 389 ({@code ldap}) or 636 ({@code ldaps}) when it names none. No other
     * key of the environment is read. Nothing on a parse failure.
     *
     * @param envField record field holding the environment ({@code Hashtable})
     */
    public static SpyProcessor jndiServer(final String envField) {
        return rec -> {
            Object env = rec.get(envField);
            if (env instanceof Map) {
                Object url = providerUrl((Map<?, ?>) env);
                if (url instanceof String) {
                    serverOf((String) url, rec);
                }
            }
            return rec;
        };
    }

    /** @return the provider URL of a JNDI environment, or null when reading it throws (a fault of the application) */
    static Object providerUrl(Map<?, ?> env) {
        try {
            return env.get("java.naming.provider.url");
        } catch (RuntimeException e) {
            return null;
        }
    }

    static void serverOf(String urls, Map<String, Object> rec) {
        String first = urls.trim();
        int sp = 0;
        while (sp < first.length() && !Character.isWhitespace(first.charAt(sp))) {
            sp++;
        }
        first = first.substring(0, sp);
        if (first.isEmpty()) {
            return;
        }
        try {
            URI uri = new URI(first);
            String host = uri.getHost();
            if (host == null) {
                return;
            }
            int port = uri.getPort();
            if (port < 0) {
                port = "ldaps".equalsIgnoreCase(uri.getScheme()) ? 636 : 389;
            }
            rec.put("HOST", host);
            rec.put("PORT", port);
        } catch (Exception e) {
            // no server attributes
        }
    }
}
