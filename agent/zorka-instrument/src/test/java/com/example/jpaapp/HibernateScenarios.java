package com.example.jpaapp;

import org.hibernate.engine.internal.StatefulPersistenceContext;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.internal.DefaultFlushEventListener;
import org.hibernate.event.spi.FlushEvent;
import org.hibernate.internal.AbstractSharedSessionContract;
import org.hibernate.internal.SessionImpl;
import org.hibernate.internal.StatelessSessionImpl;

import java.util.Map;

/** An application over the Hibernate fakes. */
public final class HibernateScenarios {

    private HibernateScenarios() {
    }

    /** @param kind {@code session}, {@code stateless} or {@code unreadable} (its context cannot be asked) */
    public static Object open(String kind) {
        switch (kind) {
            case "session":
                return new SessionImpl();
            case "stateless":
                return new StatelessSessionImpl();
            default:
                return new SessionImpl() {
                    @Override
                    public StatefulPersistenceContext getPersistenceContextInternal() {
                        throw new IllegalStateException("no context");
                    }
                };
        }
    }

    public static void work(Object session, int statements, int batches, int flushes, int entities) {
        AbstractSharedSessionContract s = (AbstractSharedSessionContract) session;
        for (int i = 0; i < statements; i++) {
            s.executeStatement();
        }
        for (int i = 0; i < batches; i++) {
            s.executeBatch();
        }
        for (int i = 0; i < flushes; i++) {
            s.flushWork();
        }
        s.load(entities);
    }

    public static boolean close(Object session) {
        AbstractSharedSessionContract s = (AbstractSharedSessionContract) session;
        s.close();
        return s.isClosed();
    }

    /** Flushes a session of a factory with that name and those properties; throws {@code failure} when given. */
    public static void flush(String name, Map<String, Object> properties, RuntimeException failure) {
        new DefaultFlushEventListener(failure)
            .onFlush(new FlushEvent(new SessionFactoryImplementor(name, properties)));
    }
}
