package reactor.core.scheduler;

/** Test stub under reactor-core's name: {@code Schedulers.fromExecutor} wraps each task in a nested runnable. */
final class ExecutorScheduler {

    static final class ExecutorPlainRunnable implements Runnable {

        private final Runnable task;

        ExecutorPlainRunnable(Runnable task) {
            this.task = task;
        }

        @Override
        public void run() {
            task.run();
        }
    }

    private ExecutorScheduler() {
    }
}
