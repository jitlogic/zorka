package io.asyncer.r2dbc.mysql.client;

import reactor.core.CoreSubscriber;

/** Fake of an exchange that waits its turn. */
final class RequestTask<T> {

    private final Disposable disposable;
    private final CoreSubscriber<?> sink;
    private final T supplier;
    private volatile boolean isCancelled;

    private RequestTask(Disposable disposable, CoreSubscriber<?> sink, T supplier) {
        this.disposable = disposable;
        this.sink = sink;
        this.supplier = supplier;
    }

    void run() {
        if (!isCancelled) {
            ((Runnable) supplier).run();
        }
    }

    void cancel(Throwable e) {
        cancel0();
        sink.onError(e);
    }

    /** The application cancels while the task waits. */
    void cancelled() {
        cancel0();
    }

    boolean isCancelled() {
        return isCancelled;
    }

    private void cancel0() {
        if (disposable != null) {
            disposable.dispose();
        }
        isCancelled = true;
    }

    static <T> RequestTask<T> wrap(Object messages, CoreSubscriber<?> sink, T supplier) {
        return new RequestTask<T>(messages != null ? new DisposableFlux(messages) : null, sink, supplier);
    }

    private static final class DisposableFlux implements Disposable {
        private final Object messages;

        private DisposableFlux(Object messages) {
            this.messages = messages;
        }

        @Override
        public void dispose() {
        }
    }
}
