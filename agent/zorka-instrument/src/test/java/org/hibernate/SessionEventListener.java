package org.hibernate;

/** Test fake of the events of a session that the agent hooks. */
public interface SessionEventListener {

    void jdbcExecuteStatementStart();

    void jdbcExecuteBatchStart();

    void flushEnd(int numberOfEntities, int numberOfCollections);

    void end();
}
