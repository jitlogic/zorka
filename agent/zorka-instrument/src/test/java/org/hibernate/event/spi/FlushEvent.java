package org.hibernate.event.spi;

import org.hibernate.engine.spi.SessionFactoryImplementor;

/** Test fake: the event of one flush and the session it flushes. */
public class FlushEvent {

    /** The part of the event's session the agent reads. */
    public static final class EventSource {

        private final SessionFactoryImplementor factory;

        public EventSource(SessionFactoryImplementor factory) {
            this.factory = factory;
        }

        public SessionFactoryImplementor getFactory() {
            return factory;
        }
    }

    private final EventSource session;

    public FlushEvent(SessionFactoryImplementor factory) {
        this.session = new EventSource(factory);
    }

    public EventSource getSession() {
        return session;
    }
}
