package com.netflix.hystrix;

/**
 * Fake of a Hystrix command: {@code execute} runs it, or its fallback when the breaker or the pool refuses it or it
 * fails; without a fallback it throws.
 */
public abstract class HystrixCommand<R> {

    /** A group or command key; the real ones print their name too. */
    private static final class Key {

        private final String name;

        Key(String name) {
            this.name = name;
        }

        public String name() {
            return name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private final Key group;
    private final Key key;
    private final boolean open;
    private final boolean full;
    private boolean successful;
    private boolean shortCircuited;
    private boolean rejected;

    protected HystrixCommand(String group, String key, boolean open, boolean full) {
        this.group = new Key(group);
        this.key = new Key(key);
        this.open = open;
        this.full = full;
    }

    protected abstract R run() throws Exception;

    protected R getFallback() {
        return null;
    }

    public R execute() {
        RuntimeException failure;
        if (open) {
            shortCircuited = true;
            failure = new IllegalStateException("short-circuited");
        } else if (full) {
            rejected = true;
            failure = new IllegalStateException("rejected");
        } else {
            try {
                R result = run();
                successful = true;
                return result;
            } catch (RuntimeException e) {
                failure = e;
            } catch (Exception e) {
                failure = new IllegalStateException(e);
            }
        }
        R fallback = getFallback();
        if (fallback == null) {
            throw failure;
        }
        return fallback;
    }

    public Object getCommandGroup() {
        return group;
    }

    public Object getCommandKey() {
        return key;
    }

    public boolean isCircuitBreakerOpen() {
        return open;
    }

    public boolean isSuccessfulExecution() {
        return successful;
    }

    public boolean isResponseShortCircuited() {
        return shortCircuited;
    }

    public boolean isResponseRejected() {
        return rejected;
    }
}
