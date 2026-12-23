package org.hibernate.engine.internal;

import org.hibernate.engine.spi.SessionEventListenerManager;

/** Test fake: a manager with no listeners of its own. */
public class SessionEventListenerManagerImpl implements SessionEventListenerManager {

    @Override
    public void jdbcExecuteStatementStart() {
    }

    @Override
    public void jdbcExecuteBatchStart() {
    }

    @Override
    public void flushEnd(int numberOfEntities, int numberOfCollections) {
    }

    @Override
    public void end() {
    }
}
