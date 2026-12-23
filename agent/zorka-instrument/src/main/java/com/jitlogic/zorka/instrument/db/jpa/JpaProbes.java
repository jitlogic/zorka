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

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcModule;

import java.util.Locale;

/** The Probes of the JPA API, under both its namespaces. */
final class JpaProbes {

    /** One guard for all operations: an operation run inside another one is part of it. */
    private static final String EM_GUARD = "jpa.em";

    private static final String[] OPERATIONS = {
        "find", "getReference", "persist", "merge", "remove", "refresh", "lock", "flush"};

    private static final String JAKARTA = "jakarta.persistence.";
    private static final String JAVAX = "javax.persistence.";

    /** Most causes of counted lock failures that are remembered. */
    private static final int MAX_CAUSES = 100000;

    private static final String OP = "JPA_OP";
    private static final String THIS = "THIS";
    private static final String KIND = "JPA_LOCK_KIND";

    private final Spy spy;
    private final ProbeGroup group;
    private final CounterMetric lockFailures;
    /** The causes of the lock failures counted so far, while they live. */
    private final WeakIdentityMap<Boolean> counted = new WeakIdentityMap<Boolean>(MAX_CAUSES);

    JpaProbes(ModuleContext ctx, ProbeGroup group) {
        this.spy = ctx.spy();
        this.group = group;
        this.lockFailures = group.metrics().counter("jpa.lock.failures", "{failure}", "jpa.lock.failures",
            "jpa.lock.failure_kind");
    }

    /** Names the operation on the JDBC Spans run inside it. */
    void entityManager(JdbcModule jdbc) {
        for (String op : OPERATIONS) {
            group.add(spy.instrument("JPA_EM_" + op.replaceAll("([A-Z])", "_$1").toUpperCase(Locale.ROOT))
                .guard(EM_GUARD)
                .onEnter(spy.put(OP, op), jdbc.opBegin("jpa.operation", OP))
                .onReturn(jdbc.opEnd())
                .onError(jdbc.opEnd())
                .include(spy.byAnyInterfaceAndMethod(JAKARTA + "EntityManager", op),
                    spy.byAnyInterfaceAndMethod(JAVAX + "EntityManager", op)));
        }
    }

    /** Counts the lock failures of the API, as they are built. */
    void lockFailures() {
        lockFailure("JPA_LOCK_OPTIMISTIC", "OptimisticLockException", "optimistic");
        lockFailure("JPA_LOCK_PESSIMISTIC", "PessimisticLockException", "pessimistic");
        lockFailure("JPA_LOCK_TIMEOUT", "LockTimeoutException", "timeout");
    }

    /** Every constructor of these classes calls {@code PersistenceException}'s, so an instance is seen once. */
    private void lockFailure(String probe, String exception, String kind) {
        group.add(spy.instrument(probe)
            .onReturn(spy.fetchArg(THIS, 0), spy.put(KIND, kind), countFailure())
            .include(spy.byMethod(0, JAKARTA + exception, "<init>", null),
                spy.byMethod(0, JAVAX + exception, "<init>", null)));
    }

    private SpyProcessor countFailure() {
        return rec -> {
            Object failure = rec.get(THIS);
            if (failure instanceof Throwable && first((Throwable) failure)) {
                lockFailures.add(1, (String) rec.get(KIND));
            }
            return rec;
        };
    }

    /**
     * A provider may convert one failure twice (Hibernate 6 does in a failing commit): both exceptions then have the
     * same cause object, and only the first counts. An exception without a cause always counts.
     */
    private boolean first(Throwable failure) {
        Throwable cause;
        try {
            cause = failure.getCause();
        } catch (RuntimeException | LinkageError e) {
            return true; // an exception class of the application's own
        }
        if (cause == null) {
            return true;
        }
        if (counted.get(cause) != null) {
            return false;
        }
        counted.put(cause, Boolean.TRUE);
        return true;
    }
}
