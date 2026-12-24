package org.springframework.transaction.support;

import org.springframework.transaction.TransactionStatus;

import java.util.function.Supplier;

/** Fake of programmatic transactions. */
public class TransactionTemplate {

    private final AbstractPlatformTransactionManager manager;

    public TransactionTemplate(AbstractPlatformTransactionManager manager) {
        this.manager = manager;
    }

    public Object execute(Supplier<Object> action) {
        TransactionStatus status = new DefaultTransactionStatus(false);
        Object result;
        try {
            result = action.get();
        } catch (RuntimeException e) {
            rollbackOnException(status, e);
            throw e;
        }
        manager.commit(status);
        return result;
    }

    private void rollbackOnException(TransactionStatus status, Throwable ex) {
        manager.rollback(status);
    }
}
