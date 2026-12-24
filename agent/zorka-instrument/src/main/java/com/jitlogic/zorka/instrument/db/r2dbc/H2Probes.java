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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbOperations;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.step;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.when;

/**
 * r2dbc-h2 1.0 and 1.1. The driver runs a statement synchronously, on the thread that subscribes, in
 * {@code SessionClient#query} or {@code #update}: each call is one {@code db} Span, without an outcome attribute, as a
 * cancel never reaches the driver. It is begun and ended through the Async Span calls all the same, because the thread
 * may be inside the Span of another request, whose released connection this one got.
 *
 * <p>The driver prepares a statement before it runs it, so bad SQL never gets to those methods: the failure of
 * {@code #createCommand} is a Span of its own, with the error. Both methods also run what the driver sends for itself
 * ({@code COMMIT}, validation); only SQL of the latest executions of the same client counts.</p>
 */
final class H2Probes {

    /** The latest executions kept per client: those assembled together and subscribed to one after the other. */
    private static final int RECENT = 16;

    private static final String CLIENT_CLASS = "io.r2dbc.h2.client.SessionClient";
    private static final String COMMAND_CLASS = "org.h2.command.CommandInterface";

    private static final String THIS = "THIS";
    private static final String COMMAND = "COMMAND";
    private static final String SQL = "SQL";
    private static final String THROWN = "THROWN";

    /** The SQL and the attributes of an execution. The caller's context is held weakly: a connection lives long. */
    private static final class Recent {

        private final R2dbcSpans.Execution execution;
        private final WeakReference<Object> parent;

        Recent(R2dbcSpans.Execution execution) {
            this.parent = new WeakReference<Object>(execution.parent());
            this.execution = execution.withoutParent();
        }
    }

    private final Spy spy;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final R2dbcSpans spans;
    /** The latest first, by {@code SessionClient}. */
    private final WeakIdentityMap<Deque<Recent>> clients = new WeakIdentityMap<Deque<Recent>>(R2dbcSpans.MAX);

    H2Probes(ModuleContext ctx, ProbeGroup group, R2dbcSpans spans) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.group = group;
        this.spans = spans;
    }

    void register() {
        spans.driver(new R2dbcDriver("io.r2dbc.h2.H2Connection", "h2") {
            @Override
            void connection(Object connection, Map<String, Object> attrs) {
                Object database = dyn.call(dyn.field(dyn.field(connection, "client"), "session"), "getDatabase");
                Object name = dyn.call(database, "getShortName");
                if (name instanceof String) {
                    attrs.put(DbMetrics.NAMESPACE, name);
                }
            }

            @Override
            void executing(Object statement, R2dbcSpans.Execution execution) {
                remember(dyn.field(statement, "client"), execution);
            }
        });
        group.add(
            spy.instrument("R2DBC_H2_CALL")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(COMMAND, 1), command(), spans.begin())
                .onReturn(spans.end())
                .onError(spy.fetchError(THROWN), thrown(), spans.end())
                .include(
                    spy.byMethod(0, CLIENT_CLASS, "query", null, COMMAND_CLASS, Spy.SM_NOARGS),
                    spy.byMethod(0, CLIENT_CLASS, "update", null, COMMAND_CLASS, "Object", Spy.SM_NOARGS)),

            // T, the time of the call, is there only at submit
            spy.instrument("R2DBC_H2_PREPARE")
                .onError(spy.fetchArg(THIS, 0), spy.fetchArg(SQL, 1), spy.fetchError(THROWN), statement(), thrown(),
                    spans.begin(), spans.endUncounted())
                .onSubmit(when(rec -> rec.get(R2dbcSpans.KEY) != null), spans.count("T"))
                .include(spy.byMethod(0, CLIENT_CLASS, "createCommand", null, "String", "io.r2dbc.h2.client.Binding",
                    Spy.SM_NOARGS)));
    }

    private void remember(Object client, R2dbcSpans.Execution execution) {
        if (client == null) {
            return;
        }
        Deque<Recent> recent = clients.get(client);
        if (recent == null) {
            recent = new ArrayDeque<Recent>();
            clients.put(client, recent);
        }
        synchronized (recent) {
            recent.addFirst(new Recent(execution));
            if (recent.size() > RECENT) {
                recent.removeLast();
            }
        }
    }

    private Recent recent(Object client, String sql) {
        Deque<Recent> recent = sql != null ? clients.get(client) : null;
        if (recent != null) {
            synchronized (recent) {
                for (Recent r : recent) {
                    if (r.execution.hasStatement(sql)) {
                        return r;
                    }
                }
            }
        }
        return null;
    }

    private SpyProcessor command() {
        return rec -> describe(rec, dyn.field(rec.get(COMMAND), "sql"));
    }

    private SpyProcessor statement() {
        return rec -> describe(rec, rec.get(SQL));
    }

    /** The key and the attributes of the Span, or no Span when the application did not execute this SQL. */
    private Map<String, Object> describe(Map<String, Object> rec, Object sql) {
        String text = sql instanceof String ? (String) sql : null;
        Recent recent = recent(rec.get(THIS), text);
        if (recent == null) {
            return null;
        }
        recent.execution.context(rec);
        rec.put(R2dbcSpans.PARENT, recent.parent.get());
        rec.put(R2dbcSpans.KEY, new Object()); // the record keeps it to the end of the call
        rec.put(R2dbcSpans.TEXT, text);
        rec.put(DbMetrics.OPERATION, DbOperations.of(text));
        return rec;
    }

    private static SpyProcessor thrown() {
        return step(rec -> {
            Object e = rec.get(THROWN);
            R2dbcSpans.error(rec, e instanceof Throwable ? (Throwable) e : null);
        });
    }
}
