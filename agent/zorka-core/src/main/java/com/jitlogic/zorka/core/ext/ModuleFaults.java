package com.jitlogic.zorka.core.ext;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Error accounting of one created Module: its error count and, for an Extension Module, the owning Extension (which
 * counts the error too and may trip). The first error of a Module is logged at WARN with its stack trace, later
 * ones at DEBUG. Lock-free: called on application threads.
 */
public final class ModuleFaults {

    private static final Logger log = LoggerFactory.getLogger(ModuleFaults.class);

    private final String moduleId;
    private final Extension extension;
    private final AtomicLong errors = new AtomicLong();

    /**
     * @param extension owning Extension, or null for a built-in Module
     */
    public ModuleFaults(String moduleId, Extension extension) {
        this.moduleId = moduleId;
        this.extension = extension;
    }

    public String moduleId() {
        return moduleId;
    }

    /** @return the owning Extension, or null for a built-in Module */
    public Extension extension() {
        return extension;
    }

    public long errors() {
        return errors.get();
    }

    /** @return true when the owning Extension is tripped (never for a built-in Module) */
    public boolean isTripped() {
        return extension != null && extension.isTripped();
    }

    /**
     * Counts an error of this Module (and of its Extension).
     *
     * @param where what failed, for the log (e.g. a processor)
     */
    public void error(Throwable e, Object where) {
        long n = errors.incrementAndGet();
        if (n == 1) {
            log.warn("Error in module " + moduleId + " (" + where + "); later errors are logged at DEBUG.", e);
        } else if (log.isDebugEnabled()) {
            log.debug("Error #" + n + " in module " + moduleId + " (" + where + ")", e);
        }
        if (extension != null) {
            extension.error(e);
        }
    }

    /**
     * @return the {@link Spy} a Module with these faults registers its spy definitions through: for an Extension
     * Module every processor is guarded
     *
     * @param onStop takes the actions to run when the Module stops
     */
    public Spy guard(SpyLib spy, Consumer<AutoCloseable> onStop) {
        return new GuardedSpy(spy, this, onStop);
    }

    /** @return the task guarded for an Extension Module, the task itself for a built-in one */
    public Runnable guard(Runnable task) {
        return extension != null ? new GuardedTask(task, this) : task;
    }

    @Override
    public String toString() {
        return moduleId;
    }
}
