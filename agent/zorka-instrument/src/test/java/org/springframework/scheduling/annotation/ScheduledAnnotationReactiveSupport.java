package org.springframework.scheduling.annotation;

import io.micrometer.observation.Observation;

import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Fake of the Spring class of 6.1 to 7.1, with its nested classes, names, access and argument types. The Publisher a
 * scheduled method returns is a {@code Consumer} that is given the subscriber of each run.
 */
abstract class ScheduledAnnotationReactiveSupport {

    /** Calls the method once; the result is subscribed to at every run. */
    @SuppressWarnings("unchecked")
    public static Runnable createSubscriptionRunnable(Method method, Object bean, Scheduled scheduled,
            Supplier<?> observationRegistrySupplier, List<Runnable> subscriptionTrackerRegistry) {
        try {
            return new SubscribingRunnable((Consumer<Object>) method.invoke(bean), subscriptionTrackerRegistry);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalArgumentException(ex);
        }
    }

    static final class SubscribingRunnable implements Runnable {

        private final Consumer<Object> publisher;
        private final List<Runnable> subscriptionTrackerRegistry;

        SubscribingRunnable(Consumer<Object> publisher, List<Runnable> subscriptionTrackerRegistry) {
            this.publisher = publisher;
            this.subscriptionTrackerRegistry = subscriptionTrackerRegistry;
        }

        @Override
        public void run() {
            subscribe(new TrackingSubscriber(this.subscriptionTrackerRegistry), null);
        }

        private void subscribe(TrackingSubscriber subscriber, Observation observation) {
            this.subscriptionTrackerRegistry.add(subscriber);
            this.publisher.accept(subscriber);
        }
    }

    private static final class TrackingSubscriber implements Runnable {

        private final List<Runnable> subscriptionTrackerRegistry;

        TrackingSubscriber(List<Runnable> subscriptionTrackerRegistry) {
            this.subscriptionTrackerRegistry = subscriptionTrackerRegistry;
        }

        /** Cancels the subscription. */
        @Override
        public void run() {
        }

        public void onError(Throwable ex) {
            this.subscriptionTrackerRegistry.remove(this);
        }

        public void onComplete() {
            this.subscriptionTrackerRegistry.remove(this);
        }
    }
}
