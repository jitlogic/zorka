package org.springframework.transaction.support;

import org.springframework.transaction.TransactionStatus;

/** Fake of the physical completion of a transaction: which of the SPI methods Spring calls, and when. */
public abstract class AbstractPlatformTransactionManager {

    private boolean rollbackOnCommitFailure;

    public void setRollbackOnCommitFailure(boolean rollbackOnCommitFailure) {
        this.rollbackOnCommitFailure = rollbackOnCommitFailure;
    }

    public final void commit(TransactionStatus status) {
        if (status.isRollbackOnly()) {
            processRollback((DefaultTransactionStatus) status);
        } else {
            processCommit((DefaultTransactionStatus) status);
        }
    }

    public final void rollback(TransactionStatus status) {
        processRollback((DefaultTransactionStatus) status);
    }

    private void processCommit(DefaultTransactionStatus status) {
        try {
            doCommit(status);
        } catch (RuntimeException e) {
            if (rollbackOnCommitFailure) {
                doRollbackOnCommitException(status, e);
            }
            throw e;
        }
    }

    private void processRollback(DefaultTransactionStatus status) {
        doRollback(status);
    }

    private void doRollbackOnCommitException(DefaultTransactionStatus status, Throwable ex) {
        doRollback(status);
    }

    protected abstract void doCommit(DefaultTransactionStatus status);

    protected abstract void doRollback(DefaultTransactionStatus status);
}
