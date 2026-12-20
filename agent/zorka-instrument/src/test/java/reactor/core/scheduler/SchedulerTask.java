package reactor.core.scheduler;

import java.util.concurrent.Callable;

/** Test stub under reactor-core's name: the task a scheduler submits for {@code schedule(Runnable)}. */
final class SchedulerTask implements Runnable, Callable<Void> {

    private final Runnable task;

    SchedulerTask(Runnable task, Object parent) {
        this.task = task;
    }

    @Override
    public Void call() {
        task.run();
        return null;
    }

    @Override
    public void run() {
        call();
    }
}
