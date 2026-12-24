package org.springframework.jdbc.support;

import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/** Fake subclass of a manager that declares both completions and calls the superclass. */
public class JdbcTransactionManager extends DataSourceTransactionManager {

    public JdbcTransactionManager(RuntimeException commitFailure, RuntimeException rollbackFailure) {
        super(commitFailure, rollbackFailure);
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
        super.doCommit(status);
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
        super.doRollback(status);
    }
}
