package com.jitlogic.zorka.core.ext;

/**
 * Scheduled task of an Extension Module: does nothing while the Extension is tripped, and counts any
 * {@link Throwable} in the Module's {@link ModuleFaults} instead of letting it cancel the schedule.
 */
public final class GuardedTask implements Runnable {

    private final Runnable task;
    private final ModuleFaults faults;

    public GuardedTask(Runnable task, ModuleFaults faults) {
        this.task = task;
        this.faults = faults;
    }

    @Override
    public void run() {
        if (faults.isTripped()) {
            return;
        }
        try {
            task.run();
        } catch (Throwable e) {
            faults.error(e, "scheduled task " + task);
        }
    }

    @Override
    public String toString() {
        return "guarded(" + faults.moduleId() + ": " + task + ")";
    }
}
