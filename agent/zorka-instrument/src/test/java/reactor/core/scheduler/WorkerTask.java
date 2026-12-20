package reactor.core.scheduler;

import java.util.concurrent.Callable;

/** Test stub under reactor-core's name: the task a scheduler's worker submits. */
final class WorkerTask implements Runnable, Callable<Void> {

    private final Runnable task;

    WorkerTask(Runnable task, Object parent) {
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
