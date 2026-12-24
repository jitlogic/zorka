package org.springframework.transaction.support;

import org.springframework.transaction.TransactionStatus;

public class DefaultTransactionStatus implements TransactionStatus {

    private final boolean rollbackOnly;

    public DefaultTransactionStatus(boolean rollbackOnly) {
        this.rollbackOnly = rollbackOnly;
    }

    @Override
    public boolean isRollbackOnly() {
        return rollbackOnly;
    }
}
