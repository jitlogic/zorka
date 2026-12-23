package org.springframework.scheduling.concurrent;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/** Fake with the members of Spring's class that the agent reads: {@code executor}, {@code beanName}, the prefix. */
public abstract class ExecutorConfigurationSupport implements ThreadFactory {

    private final AtomicInteger threads = new AtomicInteger();
    private String threadNamePrefix = getClass().getSimpleName() + "-";
    private boolean threadNamePrefixSet;
    private String beanName;
    private ExecutorService executor;

    public void setBeanName(String name) {
        this.beanName = name;
    }

    public void setThreadNamePrefix(String prefix) {
        this.threadNamePrefix = prefix;
        this.threadNamePrefixSet = true;
    }

    public String getThreadNamePrefix() {
        return threadNamePrefix;
    }

    public void initialize() {
        if (!threadNamePrefixSet && beanName != null) {
            setThreadNamePrefix(beanName + "-");
        }
        this.executor = initializeExecutor(this);
    }

    protected abstract ExecutorService initializeExecutor(ThreadFactory threadFactory);

    public void shutdown() {
        executor.shutdownNow();
    }

    @Override
    public Thread newThread(Runnable task) {
        Thread t = new Thread(task, threadNamePrefix + threads.incrementAndGet());
        t.setDaemon(true);
        return t;
    }
}
