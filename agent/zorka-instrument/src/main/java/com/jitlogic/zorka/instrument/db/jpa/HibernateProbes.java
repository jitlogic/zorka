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
package com.jitlogic.zorka.instrument.db.jpa;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

import java.util.Map;

/**
 * The Probes of Hibernate 6 and 7. A session's statements and flushes are counted as Hibernate tells its own
 * per-session {@code SessionEventListenerManager} about them, whether or not anybody listens.
 */
final class HibernateProbes {

    private static final String MANAGER = "org.hibernate.engine.spi.SessionEventListenerManager";
    private static final String SESSION = "org.hibernate.internal.AbstractSharedSessionContract";

    /** Most sessions counted at a time. */
    private static final int MAX_SESSIONS = 100000;

    private static final String THIS = "THIS";
    private static final String STATEMENTS = "HIBERNATE_STATEMENTS";
    private static final String FLUSHES = "HIBERNATE_FLUSHES";
    private static final String ENTITIES = "HIBERNATE_ENTITIES";
    private static final String EVENT = "EVENT";
    private static final String UNIT = "UNIT";
    private static final String ERR = "ERR";

    /** What one session did; a session is used by one thread at a time. */
    private static final class Counts {
        private int statements;
        private int flushes;
    }

    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final CallMetric flushDuration;
    /** By the session's event listener manager; a session that is never closed goes with it. */
    private final WeakIdentityMap<Counts> counts = new WeakIdentityMap<Counts>(MAX_SESSIONS);

    HibernateProbes(ModuleContext ctx, ProbeGroup group) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.group = group;
        this.flushDuration = group.metrics().call("hibernate.flush.duration", "s", "hibernate.flush",
            "jpa.persistence_unit.name");
    }

    /** @return number of sessions that are being counted */
    int sessions() {
        return counts.size();
    }

    /** Times every flush, by persistence unit. */
    void flushes() {
        group.add(spy.instrument("HIBERNATE_FLUSH")
            .guard("hibernate.flush")
            .onEnter(spy.fetchArg(EVENT, 1), unit())
            .onError(spy.fetchError(ERR), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
            .onSubmit(spy.callStats(flushDuration, "T", UNIT))
            .include(spy.byMethod(0, "org.hibernate.event.internal.DefaultFlushEventListener", "onFlush", null,
                "org.hibernate.event.spi.FlushEvent", Spy.SM_NOARGS)));
    }

    /** The persistence unit of the flushed session's factory; null when it has none or cannot be asked. */
    private SpyProcessor unit() {
        return rec -> {
            Object factory = dyn.call(dyn.call(rec.get(EVENT), "getSession"), "getFactory");
            Object name = dyn.call(factory, "getName");
            if (name == null) {
                name = property(dyn.call(factory, "getProperties"), "hibernate.persistenceUnitName");
            }
            rec.put(UNIT, name instanceof String ? name : null);
            return rec;
        };
    }

    private static Object property(Object properties, String key) {
        try {
            return properties instanceof Map ? ((Map<?, ?>) properties).get(key) : null;
        } catch (RuntimeException | LinkageError e) {
            return null; // a map of the application's own
        }
    }

    /** Puts the counts of a session on the Span it closes in. */
    void sessionCounts() {
        group.add(
            spy.instrument("HIBERNATE_STATEMENT")
                .onEnter(spy.fetchArg(THIS, 0), statement())
                .include(spy.byAnyInterfaceAndMethod(MANAGER, "jdbcExecuteStatementStart"),
                    spy.byAnyInterfaceAndMethod(MANAGER, "jdbcExecuteBatchStart")),
            spy.instrument("HIBERNATE_FLUSH_END")
                .onEnter(spy.fetchArg(THIS, 0), flushed())
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, MANAGER, "flushEnd", null,
                    "int", "int", Spy.SM_NOARGS)),
            // SessionImpl and StatelessSessionImpl close through here; the context is not yet cleared
            spy.instrument("HIBERNATE_SESSION_CLOSE")
                .onEnter(spy.fetchArg(THIS, 0), closing(),
                    tracer.attr("hibernate.session.statements", STATEMENTS),
                    tracer.attr("hibernate.session.flushes", FLUSHES),
                    tracer.attr("hibernate.session.entities", ENTITIES))
                .include(spy.byMethod(0, SESSION, "close", null, Spy.SM_NOARGS)));
    }

    private SpyProcessor statement() {
        return rec -> {
            Counts session = countsOf(rec.get(THIS));
            if (session != null) {
                session.statements++;
            }
            return rec;
        };
    }

    private SpyProcessor flushed() {
        return rec -> {
            Counts session = countsOf(rec.get(THIS));
            if (session != null) {
                session.flushes++;
            }
            return rec;
        };
    }

    private Counts countsOf(Object manager) {
        if (manager == null) {
            return null;
        }
        Counts ret = counts.get(manager);
        if (ret == null) {
            ret = new Counts();
            counts.put(manager, ret); // a full map drops it
        }
        return ret;
    }

    /** Takes the counts of the closing session; a session without work gets no fields. */
    private SpyProcessor closing() {
        return rec -> {
            Object session = rec.get(THIS);
            Counts done = counts.remove(dyn.call(session, "getEventListenerManager"));
            Object managed = dyn.call(dyn.call(session, "getPersistenceContextInternal"),
                "getNumberOfManagedEntities");
            Integer entities = managed instanceof Integer ? (Integer) managed : null;
            int statements = done != null ? done.statements : 0;
            if (statements > 0 || entities != null && entities > 0) {
                rec.put(STATEMENTS, statements);
                rec.put(FLUSHES, done != null ? done.flushes : 0);
                rec.put(ENTITIES, entities);
            }
            return rec;
        };
    }
}
