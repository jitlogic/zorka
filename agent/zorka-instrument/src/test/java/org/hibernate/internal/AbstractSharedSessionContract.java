package org.hibernate.internal;

import org.hibernate.engine.internal.SessionEventListenerManagerImpl;
import org.hibernate.engine.internal.StatefulPersistenceContext;
import org.hibernate.engine.spi.SessionEventListenerManager;

/** Test fake: what stateful and stateless sessions share, with the order of closing of Hibernate 6 and 7. */
public abstract class AbstractSharedSessionContract {

    private final SessionEventListenerManager events = new SessionEventListenerManagerImpl();
    protected final StatefulPersistenceContext context = new StatefulPersistenceContext();
    private boolean closed;

    public SessionEventListenerManager getEventListenerManager() {
        return events;
    }

    public StatefulPersistenceContext getPersistenceContextInternal() {
        return context;
    }

    public boolean isClosed() {
        return closed;
    }

    public void close() {
        if (closed) {
            return;
        }
        events.end();
        closed = true;
        context.clear();
    }

    /** As a query or a mutation does. */
    public void executeStatement() {
        events.jdbcExecuteStatementStart();
    }

    public void executeBatch() {
        events.jdbcExecuteBatchStart();
    }

    /** As the flush listener does for a flush that had work. */
    public void flushWork() {
        events.flushEnd(1, 0);
    }

    public void load(int entities) {
        context.add(entities);
    }
}
