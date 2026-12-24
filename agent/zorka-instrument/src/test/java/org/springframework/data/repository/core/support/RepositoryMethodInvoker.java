package org.springframework.data.repository.core.support;

import org.springframework.data.repository.query.RepositoryQuery;

import java.lang.reflect.Method;
import java.util.concurrent.Callable;

/**
 * Fake of the invoker of Spring Data Commons 4, with the fields the Probes read. The real one and its subclasses are
 * package-private.
 */
public abstract class RepositoryMethodInvoker {

    /** What the invoker runs: a query or a method of a fragment. */
    interface Invokable {
        Object invoke(Object[] args) throws Exception;
    }

    private final Method method;
    private final Class<?> returnedType;
    private final Invokable invokable;
    private final boolean suspendedDeclaredMethod;

    protected RepositoryMethodInvoker(Method method, Invokable invokable, boolean suspended) {
        this.method = method;
        this.returnedType = method.getReturnType();
        this.invokable = invokable;
        this.suspendedDeclaredMethod = suspended;
    }

    public Object invoke(Class<?> repositoryInterface, RepositoryInvocationMulticaster multicaster, Object[] args)
        throws Exception {
        return doInvoke(repositoryInterface, multicaster, args);
    }

    private Object doInvoke(Class<?> repositoryInterface, RepositoryInvocationMulticaster multicaster, Object[] args)
        throws Exception {
        return invokable.invoke(args);
    }

    public static class RepositoryQueryMethodInvoker extends RepositoryMethodInvoker {

        public RepositoryQueryMethodInvoker(Method method, RepositoryQuery query, boolean suspended) {
            super(method, query::execute, suspended);
        }
    }

    public static class RepositoryFragmentMethodInvoker extends RepositoryMethodInvoker {

        public RepositoryFragmentMethodInvoker(Method method, Callable<?> body, boolean suspended) {
            super(method, args -> body.call(), suspended);
        }
    }

    /** An invoker of Spring Data Commons 3, which has one field more. */
    public static class Version3MethodInvoker extends RepositoryFragmentMethodInvoker {

        private final boolean returnsReactiveType;

        public Version3MethodInvoker(Method method, Callable<?> body, boolean suspended, boolean returnsReactiveType) {
            super(method, body, suspended);
            this.returnsReactiveType = returnsReactiveType;
        }
    }
}
