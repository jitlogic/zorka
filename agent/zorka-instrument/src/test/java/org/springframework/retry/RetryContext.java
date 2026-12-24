package org.springframework.retry;

/** Fake of spring-retry's context: the attribute keys of the real one. */
public interface RetryContext {

    String NAME = "context.name";
    String RECOVERED = "context.recovered";
    String EXHAUSTED = "context.exhausted";
    /** Set by the templates of 2.0.13, not by 2.0.4. */
    String MAX_ATTEMPTS = "context.max-attempts";

    /** @return the failed attempts */
    int getRetryCount();

    Throwable getLastThrowable();

    Object getAttribute(String name);

    void setAttribute(String name, Object value);

    boolean hasAttribute(String name);
}
