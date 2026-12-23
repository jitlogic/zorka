package feign;

/** Test stub named as OpenFeign's target: the Feign interface a client was built for. */
public interface Target<T> {
    Class<T> type();
}
