package reactor.core.publisher;

/** Fake of Reactor's {@code FluxSink}. */
public interface FluxSink<T> {
    void next(T t);

    void complete();

    void error(Throwable e);

    boolean isCancelled();
}
