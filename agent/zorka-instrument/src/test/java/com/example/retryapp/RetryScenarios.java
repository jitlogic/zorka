package com.example.retryapp;

import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.Retryable;
import org.springframework.retry.RecoveryCallback;
import org.springframework.retry.RetryCallback;
import org.springframework.retry.RetryContext;
import org.springframework.retry.RetryState;
import org.springframework.retry.policy.SimpleRetryPolicy;
import org.springframework.retry.support.RetryTemplate;

import java.util.concurrent.Callable;

/**
 * An application over the retry fakes. An operation fails its first {@code failures} attempts with {@code failure}
 * and then answers {@code "done"}; {@code current} picks the shape of spring-retry 2.0.13 over that of 2.0.4;
 * {@code name} is what the interceptors of {@code @Retryable} put on the context, null for a template the
 * application calls itself.
 */
public final class RetryScenarios {

    private RetryScenarios() {
    }

    /** Runs the body in a Span: the test's Probe begins one here. */
    public static Object traced(Callable<?> body) throws Exception {
        return body.call();
    }

    public static Object retry(boolean current, String name, int failures, RuntimeException failure)
            throws Exception {
        return template(current).execute(callback(name, failures, failure), null, null);
    }

    /** Always fails; a recovery callback answers {@code "recovered"}. */
    public static Object recover(boolean current, String name, RuntimeException failure) throws Exception {
        RecoveryCallback<Object> recovery = context -> "recovered";
        return template(current).execute(callback(name, Integer.MAX_VALUE, failure), recovery, null);
    }

    /** As {@link #recover}, with a recovery callback that throws {@code recovery}. */
    public static Object recoverFailing(boolean current, String name, RuntimeException failure,
                                        RuntimeException recovery) throws Exception {
        RecoveryCallback<Object> failing = context -> {
            throw recovery;
        };
        return template(current).execute(callback(name, Integer.MAX_VALUE, failure), failing, null);
    }

    /** With a {@code RetryState}: the first failure reaches the caller. */
    public static Object stateful(boolean current, String name, int failures, RuntimeException failure)
            throws Exception {
        RetryState state = () -> "key";
        return template(current).execute(callback(name, failures, failure), null, state);
    }

    /** The first back-off throws {@code interrupt}. */
    public static Object interrupted(boolean current, String name, RuntimeException failure,
                                     RuntimeException interrupt) throws Exception {
        Runnable backOff = () -> {
            throw interrupt;
        };
        return new RetryTemplate(new SimpleRetryPolicy(3), current, backOff)
            .execute(callback(name, Integer.MAX_VALUE, failure), null, null);
    }

    /** Framework 7, two retries: an anonymous, package-private {@code Retryable} with the given name. */
    public static Object framework(String name, int failures, RuntimeException failure) throws RetryException {
        return framework(named(name, attempt(failures, failure)));
    }

    /** As {@link #framework} with a lambda, whose name is its class's. */
    public static Object lambda(int failures, RuntimeException failure) throws RetryException {
        Callable<Object> attempt = attempt(failures, failure);
        return framework(attempt::call);
    }

    /** Every attempt of {@code outer} runs the whole of {@code inner}. */
    public static Object nested(String outer, int outerFailures, String inner, int innerFailures,
                                RuntimeException failure) throws RetryException {
        Callable<Object> attempt = attempt(outerFailures, failure);
        return framework(named(outer, () -> {
            framework(inner, innerFailures, failure);
            return attempt.call();
        }));
    }

    /**
     * {@code levels} operations named {@code L1}…, each inside the previous one's attempt; the last {@code failing}
     * of them fail once each.
     */
    public static Object deep(int levels, int failing, RuntimeException failure) throws RetryException {
        return level(1, levels, failing, failure);
    }

    private static Object level(int level, int levels, int failing, RuntimeException failure)
            throws RetryException {
        Callable<Object> attempt = attempt(level > levels - failing ? 1 : 0, failure);
        return framework(named("L" + level, () -> {
            if (level < levels) {
                level(level + 1, levels, failing, failure);
            }
            return attempt.call();
        }));
    }

    private static Object framework(Retryable<Object> retryable) throws RetryException {
        return new org.springframework.core.retry.RetryTemplate(2).execute(retryable);
    }

    private static Retryable<Object> named(String name, Callable<Object> attempt) {
        return new Retryable<Object>() {
            @Override
            public Object execute() throws Exception {
                return attempt.call();
            }

            @Override
            public String getName() {
                return name;
            }
        };
    }

    private static Callable<Object> attempt(int failures, RuntimeException failure) {
        int[] attempts = new int[1];
        return () -> {
            if (attempts[0]++ < failures) {
                throw failure;
            }
            return "done";
        };
    }

    /** For a Probe of the test's own. */
    public static void record(Object system, Object name, Object attempts, Object outcome) {
    }

    private static RetryTemplate template(boolean current) {
        return new RetryTemplate(new SimpleRetryPolicy(3), current, () -> {
        });
    }

    private static RetryCallback<Object> callback(String name, int failures, RuntimeException failure) {
        int[] attempts = new int[1];
        return context -> {
            if (name != null) {
                context.setAttribute(RetryContext.NAME, name);
            }
            if (attempts[0]++ < failures) {
                throw failure;
            }
            return "done";
        };
    }
}
