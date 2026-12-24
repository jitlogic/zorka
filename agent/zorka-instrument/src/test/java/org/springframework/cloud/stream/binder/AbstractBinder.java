package org.springframework.cloud.stream.binder;

/**
 * Fake of the base of all binders. Generic as the real class is, so that javac adds to a subclass the bridge methods
 * the real binders have. The real {@code Binding} is any object here.
 */
public abstract class AbstractBinder<T, C extends ConsumerProperties, P extends ProducerProperties> {

    public final Object bindConsumer(String name, String group, T target, C properties) {
        return doBindConsumer(name, group, target, properties);
    }

    protected abstract Object doBindConsumer(String name, String group, T inputTarget, C properties);

    public final Object bindProducer(String name, T outboundBindTarget, P properties) {
        return doBindProducer(name, outboundBindTarget, properties);
    }

    protected abstract Object doBindProducer(String name, T outboundBindTarget, P properties);
}
