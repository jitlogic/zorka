package reactor.core.scheduler;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/** Test helper (no reactor-core class): submits tasks the way reactor-core's schedulers do. */
public final class TestSchedulers {

    private TestSchedulers() {
    }

    /** {@code Scheduler.schedule}: a {@code SchedulerTask} submitted as a {@code Callable}. */
    public static Future<?> schedule(ExecutorService exec, Runnable task) {
        return exec.submit((java.util.concurrent.Callable<Void>) new SchedulerTask(task, null));
    }

    /** {@code Worker.schedule}: a {@code WorkerTask} submitted as a {@code Runnable}. */
    public static Future<?> worker(ExecutorService exec, Runnable task) {
        return exec.submit((Runnable) new WorkerTask(task, null));
    }

    /** {@code Schedulers.fromExecutor}: an {@code ExecutorPlainRunnable}. */
    public static Future<?> fromExecutor(ExecutorService exec, Runnable task) {
        return exec.submit(new ExecutorScheduler.ExecutorPlainRunnable(task));
    }

    /** The virtual-thread bounded elastic scheduler's task. */
    public static Future<?> virtual(ExecutorService exec, Runnable task) {
        return exec.submit((Runnable) new BoundedElasticThreadPerTaskScheduler.SchedulerTask(task));
    }

    /** A task made on this thread, to run later anywhere. */
    public static Runnable task(Runnable task) {
        return new SchedulerTask(task, null);
    }
}
