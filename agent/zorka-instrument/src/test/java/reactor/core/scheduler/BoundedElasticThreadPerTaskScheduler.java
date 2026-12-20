package reactor.core.scheduler;

/** Test stub under reactor-core's name: the virtual-thread bounded elastic scheduler (Java 21 entries) and its task. */
final class BoundedElasticThreadPerTaskScheduler {

    static final class SchedulerTask implements Runnable, java.util.concurrent.Callable<Void> {

        private final Runnable task;

        SchedulerTask(Runnable task) {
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

    private BoundedElasticThreadPerTaskScheduler() {
    }
}
