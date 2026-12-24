/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.db.springdata;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Probes of Spring Data 3.0 to 4.2 (group {@code spring.data}).
 *
 * <ul>
 *   <li>{@code SD_REPOSITORY}: a repository call, from its proxy to the query or the method of a fragment that does the
 *       work: a {@code db} Span around the Spans of the store, and a record of the metric. A reactive call returns
 *       before its store work runs and is left out entirely. The transaction around a CRUD method is begun and
 *       committed outside of it.</li>
 *   <li>{@code SD_QUERY_KIND}: the query object run by a call of a query method: how the query was given.</li>
 *   <li>{@code SD_AGGREGATE}, {@code SD_AGGREGATE_ARG2}: the outermost operation of Data JDBC's aggregate template on the
 *       thread (guard {@value #GUARD_AGGREGATE}): its name and entity on the Span around it and on the JDBC Spans inside
 *       it, and a record of its metric. Two definitions, as the entity is in the first or the second argument, and a
 *       fetch of an argument a method does not have fails the instrumentation of its class.</li>
 *   <li>{@code SD_REST}: the repository and entity of a Data REST request, when its argument is resolved, on the HTTP
 *       server Span of the request. The bridge method of the resolver returns {@code Object} and is not matched.</li>
 * </ul>
 *
 * <p>Only the classes of arguments are read, never their values.</p>
 */
final class SpringDataProbes {

    static final String GUARD_AGGREGATE = "spring.data.aggregate";

    private static final String SUPPORT = "org.springframework.data.repository.core.support.";

    private static final String REPOSITORY_NAME = "spring.data.repository.name";
    private static final String REPOSITORY_METHOD = "spring.data.repository.method";
    private static final String QUERY_KIND = "spring.data.query.kind";

    private static final String AGGREGATE_OPERATION = "spring.data.aggregate.operation";
    private static final String ENTITY_NAME = "spring.data.entity.name";

    private static final String REST = "org.springframework.data.rest.webmvc.";

    private static final String AGGREGATES = "org.springframework.data.jdbc.core.JdbcAggregateOperations";
    private static final String QUERY = "org.springframework.data.relational.core.query.Query";

    /** The operations of Data JDBC 3.0 to 4.2; getters are left out. */
    private static final String AGGREGATE_METHODS = "~(count|delete|deleteAll|deleteAllById|deleteAllByQuery|deleteById"
        + "|exists|existsById|findAll|findAllById|findById|findOne|insert|insertAll|save|saveAll|streamAll"
        + "|streamAllByIds|update|updateAll|upsert)";

    /** Values of {@link #openCall}: a call of a query method whose query has not run yet, and any other call. */
    private static final String PENDING = "pending";
    private static final String DONE = "done";

    private static final String THIS = "THIS";
    private static final String ERR = "ERR";
    private static final String REPOSITORY = "SD_REPOSITORY";
    private static final String METHOD = "SD_METHOD";
    private static final String FUNCTION = "SD_FUNCTION";
    private static final String KIND = "SD_KIND";
    private static final String OUTER = "SD_OUTER";
    private static final String STATEMENTS = "SD_STATEMENTS";
    private static final String RESOLVED = "SD_RESOLVED";
    private static final String OPERATION = "SD_OPERATION";
    private static final String ENTITY = "SD_ENTITY";

    private final ModuleContext ctx;
    private final ProbeGroup group;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final TracerModule tm;
    private final RepositoryKinds kinds;
    private final JdbcModule jdbc;

    /** The innermost synchronous repository call of the thread. */
    private final ThreadLocal<String> openCall = new ThreadLocal<String>();

    SpringDataProbes(ModuleContext ctx, ProbeGroup group, RepositoryKinds kinds, JdbcModule jdbc) {
        this.ctx = ctx;
        this.group = group;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.tm = ctx.require(TracerModule.class);
        this.kinds = kinds;
        this.jdbc = jdbc;
    }

    /** @return the state of the calling thread's repository call; null outside one */
    String openCallOfThread() {
        return openCall.get();
    }

    void repositories() {
        CallMetric metric = group.metrics().call("spring.data.repository.invocation.duration", "s",
            "spring.data.repository", REPOSITORY_NAME, REPOSITORY_METHOD);
        List<SpyDefArg> enter = new ArrayList<SpyDefArg>(Arrays.asList(
            spy.fetchArg(THIS, 0), spy.fetchArg(REPOSITORY, 1), describe()));
        List<SpyDefArg> error = new ArrayList<SpyDefArg>(Arrays.asList(
            spy.fetchError(ERR), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}")));
        List<SpyDefArg> exit = new ArrayList<SpyDefArg>();
        if (tm.traceEnabled()) {
            enter.addAll(Arrays.asList(
                tracer.begin(TraceTypes.DB, tm.minTraceTime()), tracer.formatAttrs(ctx.agentAttrs()),
                // the store Spans below find their parent here; an internal Span, whatever the kind of the Span around it
                tm.dtraceEnabled() ? tracer.injectContext(Tracer.DFK_COMPONENT, null, null) : null,
                tracer.attr(REPOSITORY_NAME, REPOSITORY), tracer.attr(REPOSITORY_METHOD, METHOD),
                tracer.attr("code.function.name", FUNCTION), tracer.attr(QUERY_KIND, KIND),
                open(), jdbc.opBegin(REPOSITORY_NAME, REPOSITORY, REPOSITORY_METHOD, METHOD)));
            exit.addAll(Arrays.asList(close(), tracer.attr("spring.data.statement.count", STATEMENTS)));
            error.addAll(1, exit);
            error.addAll(Arrays.asList(
                tracer.flags(Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK), tracer.attr("error.type", Spy.ERROR_TYPE)));
        }
        group.add(spy.instrument("SD_REPOSITORY")
            .onEnter(enter.toArray(new SpyDefArg[0]))
            .onReturn(exit.toArray(new SpyDefArg[0]))
            .onError(error.toArray(new SpyDefArg[0]))
            .onSubmit(spy.callStats(metric, "T", REPOSITORY, METHOD))
            .include(spy.byMethod(0, SUPPORT + "RepositoryMethodInvoker", "invoke", null, "java.lang.Class",
                SUPPORT + "RepositoryInvocationMulticaster", "java.lang.Object[]", Spy.SM_NOARGS)));
    }

    /** Needs the Spans of {@link #repositories}. */
    void queryKinds() {
        group.add(spy.instrument("SD_QUERY_KIND")
            .onEnter(spy.fetchArg(THIS, 0), kind(), tracer.attr(QUERY_KIND, KIND))
            .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC,
                "org.springframework.data.repository.query.RepositoryQuery", "execute", null,
                "java.lang.Object[]", Spy.SM_NOARGS)));
    }

    void aggregates() {
        CallMetric metric = group.metrics().call("spring.data.aggregate.operation.duration", "s",
            "spring.data.aggregate", ENTITY_NAME, AGGREGATE_OPERATION);
        String object = "java.lang.Object";
        String iterable = "java.lang.Iterable";
        String type = "java.lang.Class";
        aggregate("SD_AGGREGATE", 1, metric,
            aggregateMethods(object, Spy.SM_NOARGS), aggregateMethods(iterable, Spy.SM_NOARGS), aggregateMethods(type));
        aggregate("SD_AGGREGATE_ARG2", 2, metric,
            aggregateMethods(object, type), aggregateMethods(iterable, type), aggregateMethods(QUERY, type));
    }

    private SpyMatcher aggregateMethods(String... args) {
        return spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, AGGREGATES, AGGREGATE_METHODS, null, args);
    }

    /** @param arg index of the argument that names the entity */
    private void aggregate(String probe, int arg, CallMetric metric, SpyMatcher... methods) {
        List<SpyDefArg> enter = new ArrayList<SpyDefArg>(Arrays.asList(
            spy.fetchArg(ENTITY, arg), spy.get(OPERATION, ".CTX", "methodName"), entity()));
        if (tm.traceEnabled()) {
            enter.addAll(Arrays.asList(
                tracer.attr(AGGREGATE_OPERATION, OPERATION), tracer.attr(ENTITY_NAME, ENTITY),
                jdbc.opBegin(AGGREGATE_OPERATION, OPERATION, ENTITY_NAME, ENTITY)));
        }
        group.add(spy.instrument(probe)
            .guard(GUARD_AGGREGATE)
            .onEnter(enter.toArray(new SpyDefArg[0]))
            .onReturn(jdbc.opEnd())
            .onError(spy.fetchError(ERR), jdbc.opEnd(), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
            .onSubmit(spy.callStats(metric, "T", ENTITY, OPERATION))
            .include(methods));
    }

    /** Turns the argument in {@link #ENTITY} into the simple name of its class; an {@code Iterable} is not iterated. */
    private static SpyProcessor entity() {
        return rec -> {
            Object arg = rec.put(ENTITY, null); // never the value itself, whatever its class does
            Class<?> type = arg instanceof Class ? (Class<?>) arg
                : arg != null && !(arg instanceof Iterable) ? arg.getClass() : null;
            rec.put(ENTITY, type != null ? type.getSimpleName() : null);
            return rec;
        };
    }

    void rest(HttpModule http) {
        group.add(spy.instrument("SD_REST")
            .onReturn(spy.fetchRetVal(RESOLVED), restRequest(http))
            .include(spy.byMethod(Spy.AC_PUBLIC, REST + "config.RootResourceInformationHandlerMethodArgumentResolver",
                "resolveArgument", REST + "RootResourceInformation")));
    }

    private SpyProcessor restRequest(HttpModule http) {
        return rec -> {
            Object resolved = rec.get(RESOLVED);
            serverAttr(http, ENTITY_NAME, dyn.get(resolved, "domainType"));
            serverAttr(http, REPOSITORY_NAME,
                dyn.get(resolved, "resourceMetadata", "repositoryMetadata", "repositoryInterface"));
            return rec;
        };
    }

    private static void serverAttr(HttpModule http, String name, Object type) {
        if (type instanceof Class) {
            http.setServerAttr(name, ((Class<?>) type).getSimpleName());
        }
    }

    /** The names of the call; drops the record, and so the whole call, of a reactive one. */
    private SpyProcessor describe() {
        return rec -> {
            Object invoker = rec.get(THIS);
            if (kinds.reactive(invoker)) {
                return null;
            }
            Object repository = rec.get(REPOSITORY);
            Object method = dyn.field(invoker, "method");
            String methodName = method instanceof Method ? ((Method) method).getName() : null;
            if (repository instanceof Class) {
                Class<?> type = (Class<?>) repository;
                rec.put(REPOSITORY, type.getSimpleName());
                rec.put(FUNCTION, methodName != null ? type.getName() + "." + methodName : null);
            } else {
                rec.put(REPOSITORY, null);
            }
            rec.put(METHOD, methodName);
            rec.put(KIND, kinds.fragment(invoker) ? RepositoryKinds.FRAGMENT : null);
            return rec;
        };
    }

    private SpyProcessor open() {
        return rec -> {
            rec.put(OUTER, openCall.get());
            openCall.set(rec.get(KIND) != null ? DONE : PENDING);
            return rec;
        };
    }

    /** Ends what {@link #open} and {@code opBegin} began, both in one processor. */
    private SpyProcessor close() {
        SpyProcessor opEnd = jdbc.opEnd();
        return rec -> {
            Object outer = rec.get(OUTER);
            if (outer != null) {
                openCall.set((String) outer);
            } else {
                openCall.remove();
            }
            opEnd.process(rec);
            Object execs = rec.get(JdbcModule.OP_EXECS);
            if (execs instanceof Integer && (Integer) execs > 0) {
                rec.put(STATEMENTS, execs);
            }
            return rec;
        };
    }

    /** The kind of the query in {@code THIS}, for the first one a call of a query method runs. */
    private SpyProcessor kind() {
        return rec -> {
            if (PENDING.equals(openCall.get())) {
                openCall.set(DONE);
                rec.put(KIND, kinds.queryKind(rec.get(THIS)));
                return rec;
            }
            return null;
        };
    }
}
