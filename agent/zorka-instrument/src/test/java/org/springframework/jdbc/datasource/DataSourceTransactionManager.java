package org.springframework.jdbc.datasource;

import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/** Fake manager: its completions throw the failures it was built with. */
public class DataSourceTransactionManager extends AbstractPlatformTransactionManager {

    private final RuntimeException commitFailure;
    private final RuntimeException rollbackFailure;

    public DataSourceTransactionManager(RuntimeException commitFailure, RuntimeException rollbackFailure) {
        this.commitFailure = commitFailure;
        this.rollbackFailure = rollbackFailure;
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
        if (commitFailure != null) {
            throw commitFailure;
        }
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
        if (rollbackFailure != null) {
            throw rollbackFailure;
        }
    }
}
