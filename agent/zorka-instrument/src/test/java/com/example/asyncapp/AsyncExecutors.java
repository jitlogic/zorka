package com.example.asyncapp;

import java.util.concurrent.Executor;

/** Executors with the members of Spring's that name them; each passes its tasks to a JDK executor. */
final class AsyncExecutors {

    private AsyncExecutors() {
    }

    /** As {@code TaskExecutorAdapter}: no name at all. */
    static class Adapter implements Executor {

        private final Executor delegate;

        Adapter(Executor delegate) {
            this.delegate = delegate;
        }

        @Override
        public void execute(Runnable task) {
            delegate.execute(task);
        }
    }

    /** As {@code SimpleAsyncTaskExecutor} ({@code CustomizableThreadCreator}): a prefix, no bean name. */
    static class Prefixed extends Adapter {

        private final String prefix;

        Prefixed(Executor delegate, String prefix) {
            super(delegate);
            this.prefix = prefix;
        }

        public String getThreadNamePrefix() {
            return prefix;
        }
    }

    /** As {@code ExecutorConfigurationSupport}: a bean name in a private field without a getter. */
    static class Configured extends Prefixed {

        private final String beanName;

        Configured(Executor delegate, String prefix, String beanName) {
            super(delegate, prefix);
            this.beanName = beanName;
        }
    }

    /** As {@code ThreadPoolTaskExecutor}: the field is declared by a superclass. */
    static class Pooled extends Configured {

        Pooled(Executor delegate, String prefix, String beanName) {
            super(delegate, prefix, beanName);
        }
    }
}
