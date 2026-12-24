package org.springframework.retry.context;

import org.springframework.retry.RetryContext;

import java.util.HashMap;
import java.util.Map;

/** Fake of spring-retry's context base class. */
public class RetryContextSupport implements RetryContext {

    private final Map<String, Object> attributes = new HashMap<String, Object>();
    private int count;
    private Throwable lastThrowable;

    @Override
    public int getRetryCount() {
        return count;
    }

    @Override
    public Throwable getLastThrowable() {
        return lastThrowable;
    }

    public void registerThrowable(Throwable thrown) {
        lastThrowable = thrown;
        count++;
    }

    @Override
    public Object getAttribute(String name) {
        return attributes.get(name);
    }

    @Override
    public void setAttribute(String name, Object value) {
        attributes.put(name, value);
    }

    @Override
    public boolean hasAttribute(String name) {
        return attributes.containsKey(name);
    }
}
