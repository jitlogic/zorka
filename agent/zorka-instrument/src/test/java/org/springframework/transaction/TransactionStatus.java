package org.springframework.transaction;

public interface TransactionStatus {

    boolean isRollbackOnly();
}
