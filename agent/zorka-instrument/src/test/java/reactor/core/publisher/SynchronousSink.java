package reactor.core.publisher;

/** Fake of Reactor's {@code SynchronousSink}. */
public interface SynchronousSink<T> {
    void next(T t);

    void error(Throwable e);
}
