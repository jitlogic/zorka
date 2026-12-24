package com.example.springtxapp;

import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.Callable;

/** An application over the spring-tx fakes; {@code kind} is {@code datasource} or {@code jdbc} (its subclass). */
public final class SpringTxScenarios {

    private SpringTxScenarios() {
    }

    /** Runs the body in a Span: the test's Probe begins one here. */
    public static Object traced(Callable<?> body) throws Exception {
        return body.call();
    }

    private static AbstractPlatformTransactionManager manager(String kind, RuntimeException commitFailure,
                                                              RuntimeException rollbackFailure) {
        return "jdbc".equals(kind) ? new JdbcTransactionManager(commitFailure, rollbackFailure)
            : new DataSourceTransactionManager(commitFailure, rollbackFailure);
    }

    /** Commits; with {@code thenRollback} a failed commit is rolled back. */
    public static void commit(String kind, RuntimeException failure, boolean thenRollback) {
        commit(kind, failure, thenRollback, null);
    }

    /** As {@link #commit(String, RuntimeException, boolean)}, with a rollback that fails too. */
    public static void commit(String kind, RuntimeException failure, boolean thenRollback,
                              RuntimeException rollbackFailure) {
        AbstractPlatformTransactionManager manager = manager(kind, failure, rollbackFailure);
        manager.setRollbackOnCommitFailure(thenRollback);
        manager.commit(new DefaultTransactionStatus(false));
    }

    public static void rollback(String kind, RuntimeException failure) {
        manager(kind, null, failure).rollback(new DefaultTransactionStatus(false));
    }

    public static void commitRollbackOnly(String kind) {
        manager(kind, null, null).commit(new DefaultTransactionStatus(true));
    }

    /** A transactional method that threw {@code thrown}: completes as the interceptor of 6.x (2) or 7.x (3). */
    public static void intercept(int arguments, Throwable thrown, Runnable completion) {
        new Interceptor().complete(arguments, thrown, completion);
    }

    private static final class Interceptor extends TransactionAspectSupport {

        void complete(int arguments, Throwable thrown, Runnable completion) {
            TransactionInfo info = new TransactionInfo(completion);
            if (arguments == 2) {
                completeTransactionAfterThrowing(info, thrown);
            } else {
                completeTransactionAfterThrowing(info, null, thrown);
            }
        }
    }

    /** A programmatic transaction whose callback throws {@code failure}. */
    public static Object template(RuntimeException failure) {
        return template(failure, null);
    }

    /** As {@link #template(RuntimeException)}, with a rollback that fails too. */
    public static Object template(RuntimeException failure, RuntimeException rollbackFailure) {
        return new TransactionTemplate(manager("datasource", null, rollbackFailure)).execute(() -> {
            throw failure;
        });
    }
}
