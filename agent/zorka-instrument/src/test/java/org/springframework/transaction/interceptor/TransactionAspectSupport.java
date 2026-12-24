package org.springframework.transaction.interceptor;

/**
 * Fake with both shapes of {@code completeTransactionAfterThrowing}: 6.x has the one with two arguments, 7.x the one
 * with the callback. The completion of the transaction is what the info was built with.
 */
public class TransactionAspectSupport {

    protected void completeTransactionAfterThrowing(TransactionInfo info, Throwable ex) {
        info.completion.run();
    }

    protected void completeTransactionAfterThrowing(TransactionInfo info, InvocationCallback invocation,
                                                    Throwable ex) {
        info.completion.run();
    }

    public static final class TransactionInfo {

        private final Runnable completion;

        public TransactionInfo(Runnable completion) {
            this.completion = completion;
        }
    }

    public interface InvocationCallback {

        Object proceedWithInvocation() throws Throwable;
    }
}
