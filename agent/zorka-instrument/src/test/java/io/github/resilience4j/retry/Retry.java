package io.github.resilience4j.retry;

import java.util.concurrent.Callable;

/** Fake of Resilience4j's interface: the shape of its synchronous decorators. */
public interface Retry {

    Context context();

    /** The body of the lambda the real method returns. */
    static <T> Callable<T> decorateCallable(Retry retry, Callable<T> callable) {
        return () -> {
            Context context = retry.context();
            do {
                try {
                    T result = callable.call();
                    if (!context.onResult(result)) {
                        context.onComplete();
                        return result;
                    }
                } catch (Exception e) {
                    context.onError(e);
                }
            } while (true);
        };
    }

    interface Context {

        void onComplete();

        boolean onResult(Object result);

        void onError(Exception exception) throws Exception;

        void onRuntimeError(RuntimeException exception);
    }
}
