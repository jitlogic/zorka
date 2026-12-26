package com.jitlogic.zorka.core.ext;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One Extension known to an {@link ExtensionManager}: listed in {@code extensions} or attached. Its jar, class
 * loader and catalog instance are created once per JVM; status and counters change on start and reload.
 */
public final class Extension {

    private static final Logger log = LoggerFactory.getLogger(Extension.class);

    private final String id;
    private final boolean attached;
    private final ExtensionManager manager;

    private volatile String version;
    private final AtomicReference<ExtensionStatus> status = new AtomicReference<ExtensionStatus>();
    private volatile String reason;
    private volatile ExtensionClassLoader classLoader;
    private volatile ExtensionCatalog catalog;
    /** Why its catalog could not be loaded (the loader exists, so it is not retried), or null. */
    private volatile String loadFailure;

    private final AtomicLong errors = new AtomicLong();
    private final AtomicLong configErrors = new AtomicLong();

    /** Errors after which the Extension trips; 0 = never. */
    private volatile long errorLimit;
    /** Counted down when the stop of a trip has finished; renewed by {@link #reset()}. */
    private volatile CountDownLatch stopped = new CountDownLatch(1);

    Extension(String id, boolean attached, ExtensionManager manager) {
        this.id = id;
        this.attached = attached;
        this.manager = manager;
    }

    public String id() {
        return id;
    }

    /** @return version from the manifest, or null when unknown */
    public String version() {
        return version;
    }

    public ExtensionStatus status() {
        return status.get();
    }

    /** @return true when tripped: its processors, keys and tasks do nothing */
    public boolean isTripped() {
        return status.get() == ExtensionStatus.TRIPPED;
    }

    /** @return why the Extension is refused or disabled, or null */
    public String reason() {
        return reason;
    }

    /** @return errors of its Modules (processors, keys, scheduled tasks) since the last start or reload */
    public long errors() {
        return errors.get();
    }

    /** @return configuration errors (refusal, refused entries and keys, failed Modules) since the last start or reload */
    public long configErrors() {
        return configErrors.get();
    }

    /** @return the Extension's class loader, or null (refused, or attached) */
    public ExtensionClassLoader classLoader() {
        return classLoader;
    }

    /** @return true for an Extension attached from the class path */
    public boolean isAttached() {
        return attached;
    }

    ExtensionCatalog catalog() {
        return catalog;
    }

    String loadFailure() {
        return loadFailure;
    }

    void setLoadFailure(String loadFailure) {
        this.loadFailure = loadFailure;
    }

    void setVersion(String version) {
        this.version = version;
    }

    void setClassLoader(ExtensionClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    void setCatalog(ExtensionCatalog catalog) {
        this.catalog = catalog;
    }

    void setStatus(ExtensionStatus status, String reason) {
        this.status.set(status);
        this.reason = reason;
    }

    void setErrorLimit(long errorLimit) {
        this.errorLimit = errorLimit;
    }

    /**
     * Counts an error of one of its Modules (also in {@code EXT_ERRORS}). The error that reaches
     * {@code ext.error.limit} trips the Extension: one ERROR is logged and its Modules are stopped asynchronously.
     * Never blocks and takes no lock, so it is safe on application threads.
     */
    public void error(Throwable e) {
        long n = errors.incrementAndGet();
        AgentDiagnostics.inc(AgentDiagnostics.EXT_ERRORS);
        long limit = errorLimit;
        if (limit > 0 && n >= limit && status.compareAndSet(ExtensionStatus.LOADED, ExtensionStatus.TRIPPED)) {
            log.error("Extension " + id + " tripped after " + n + " errors (" + manager.nameOf("ext.error.limit")
                    + " = " + limit + "); last error: " + e, e);
            manager.stopTripped(this, stopped);
        }
    }

    /**
     * Waits for the asynchronous stop of a trip.
     *
     * @return true when the Extension is not tripped, or the stop of its trip finished in time
     */
    public boolean awaitStop(long millis) throws InterruptedException {
        return !isTripped() || stopped.await(millis, TimeUnit.MILLISECONDS);
    }

    /** Counts a configuration error of this Extension. */
    public void configError() {
        configErrors.incrementAndGet();
    }

    /** Resets the counters (start and reload). */
    void reset() {
        errors.set(0);
        configErrors.set(0);
        stopped = new CountDownLatch(1);
    }

    @Override
    public String toString() {
        return id;
    }
}
