package com.example.schedulingapp;

import org.springframework.scheduling.support.ScheduledMethodRunnable;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Entry points of the fake application of the {@code spring/scheduling} tests, with JDK types only. */
public final class SchedulingScenarios {

    private static final String REACTIVE_SUPPORT =
        "org.springframework.scheduling.annotation.ScheduledAnnotationReactiveSupport";

    private SchedulingScenarios() {
    }

    /** Runs the body in a Span: the test's Probe begins one here. */
    public static Object traced(Callable<?> body) throws Exception {
        return body.call();
    }

    public static Object foo(Runnable body) {
        return new Foo(body);
    }

    /** {@link Foo} as a CGLIB proxy. */
    public static Object cglib(Runnable body) {
        return new Foo$$SpringCGLIB$$0(body);
    }

    /** {@link Foo} as a JDK proxy of {@link Ticker}. */
    public static Object proxy(Runnable body) {
        Foo foo = new Foo(body);
        InvocationHandler handler = (proxy, method, args) -> {
            foo.tick();
            return null;
        };
        return Proxy.newProxyInstance(Foo.class.getClassLoader(), new Class<?>[] {Ticker.class}, handler);
    }

    /** What Spring schedules for {@code @Scheduled void tick()} of the bean. */
    public static Runnable scheduled(Object bean) throws Exception {
        Class<?> c = Proxy.isProxyClass(bean.getClass()) ? Ticker.class : bean.getClass();
        return scheduled(bean, c.getMethod("tick"));
    }

    public static Runnable scheduled(Object bean, Method method) {
        return new ScheduledMethodRunnable(bean, method);
    }

    /**
     * What Spring schedules for {@code @Scheduled} on the reactive method {@code reactiveTick()} of a bean.
     *
     * @param publisher is given the subscriber of each run
     * @param open      the subscriptions without an end, as Spring keeps them
     */
    public static Runnable reactive(Consumer<Object> publisher, List<Runnable> open) throws Exception {
        Object bean = new Reactive(publisher);
        for (Method m : Class.forName(REACTIVE_SUPPORT).getDeclaredMethods()) {
            if (m.getName().equals("createSubscriptionRunnable")) {
                m.setAccessible(true);
                return (Runnable) m.invoke(null, Reactive.class.getMethod("reactiveTick"), bean, null, null, open);
            }
        }
        throw new NoSuchMethodException("createSubscriptionRunnable");
    }

    /** As {@link #reactive}, not made by {@code createSubscriptionRunnable}. */
    public static Runnable unnamed(Consumer<Object> publisher, List<Runnable> open) throws Exception {
        Constructor<?> c = Class.forName(REACTIVE_SUPPORT + "$SubscribingRunnable")
            .getDeclaredConstructor(Consumer.class, List.class);
        c.setAccessible(true);
        return (Runnable) c.newInstance(publisher, open);
    }

    public static void complete(Object subscriber) throws Exception {
        signal(subscriber, "onComplete");
    }

    public static void error(Object subscriber, Throwable error) throws Exception {
        signal(subscriber, "onError", error);
    }

    public static void cancel(Object subscriber) {
        ((Runnable) subscriber).run();
    }

    private static void signal(Object subscriber, String name, Object... args) throws Exception {
        for (Method m : subscriber.getClass().getDeclaredMethods()) {
            if (m.getName().equals(name)) {
                m.setAccessible(true);
                m.invoke(subscriber, args);
                return;
            }
        }
        throw new NoSuchMethodException(name);
    }
}
