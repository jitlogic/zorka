package com.example.springdataapp;

import org.springframework.data.repository.core.support.RepositoryMethodInvoker;

import java.lang.reflect.Method;
import java.util.concurrent.Callable;

/** Repository calls over the Spring Data fakes; the tests reach them with JDK types only. */
public final class SpringDataScenarios {

    private SpringDataScenarios() {
    }

    /** Runs the body in a Span: the test's Probe begins one here. */
    public static Object traced(Callable<?> body) throws Exception {
        return body.call();
    }

    /**
     * One call of a repository method, as its proxy makes it.
     *
     * @param method a method of {@link ItemRepository} or {@link OrderRepository}
     * @param query  class name of the query object; null for a method of a fragment
     * @param body   the store work
     */
    public static Object call(String method, String query, Callable<?> body) throws Exception {
        for (Class<?> repository : new Class<?>[]{ItemRepository.class, OrderRepository.class}) {
            for (Method m : repository.getMethods()) {
                if (m.getName().equals(method)) {
                    boolean suspended = method.endsWith("Suspended");
                    RepositoryMethodInvoker invoker = query != null
                        ? new RepositoryMethodInvoker.RepositoryQueryMethodInvoker(m, Queries.of(query, body), suspended)
                        : new RepositoryMethodInvoker.RepositoryFragmentMethodInvoker(m, body, suspended);
                    return invoker.invoke(repository, null, new Object[]{1});
                }
            }
        }
        throw new IllegalArgumentException(method);
    }

    /** Runs a query object on its own, outside any repository call. */
    public static Object query(String query, Callable<?> body) {
        return Queries.of(query, body).execute(new Object[0]);
    }
}
