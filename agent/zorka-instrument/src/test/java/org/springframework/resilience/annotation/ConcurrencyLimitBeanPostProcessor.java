package org.springframework.resilience.annotation;

import org.springframework.resilience.InvocationRejectedException;
import org.springframework.util.ConcurrencyThrottleSupport;

import java.util.concurrent.Callable;

/**
 * Fake with the private nested throttle interceptors of the real one (7.0.12): the one that rejects is a subclass of
 * the one that blocks.
 */
public class ConcurrencyLimitBeanPostProcessor {

    private static class ResilienceConcurrencyThrottleInterceptor extends ConcurrencyThrottleSupport {

        private final String identifier;

        private final Object target;

        public ResilienceConcurrencyThrottleInterceptor(int concurrencyLimit, String identifier, Object target) {
            setConcurrencyLimit(concurrencyLimit);
            this.identifier = identifier;
            this.target = target;
        }

        @Override
        protected void onAccessRejected(String msg) {
            throw new InvocationRejectedException(msg + " " + identifier, target);
        }

        /** As {@code ConcurrencyThrottleInterceptor.invoke}. */
        Object invoke(Callable<?> body) throws Exception {
            beforeAccess();
            try {
                return body.call();
            } finally {
                afterAccess();
            }
        }
    }

    private static class RejectingConcurrencyThrottleInterceptor extends ResilienceConcurrencyThrottleInterceptor {

        public RejectingConcurrencyThrottleInterceptor(int concurrencyLimit, String identifier, Object target) {
            super(concurrencyLimit, identifier, target);
        }

        @Override
        protected void onLimitReached() {
            onAccessRejected("Concurrency limit reached: " + getConcurrencyLimit() + " - not allowed to enter");
        }
    }

    public static ConcurrencyThrottleSupport interceptor(int limit, String identifier, boolean reject) {
        return reject ? new RejectingConcurrencyThrottleInterceptor(limit, identifier, new Object())
            : new ResilienceConcurrencyThrottleInterceptor(limit, identifier, new Object());
    }

    public static Object invoke(ConcurrencyThrottleSupport interceptor, Callable<?> body) throws Exception {
        return ((ResilienceConcurrencyThrottleInterceptor) interceptor).invoke(body);
    }
}
