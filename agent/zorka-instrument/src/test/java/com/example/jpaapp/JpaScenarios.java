package com.example.jpaapp;

import com.jitlogic.zorka.instrument.db.jdbc.fake.JdbcScenarios;

import java.sql.SQLException;
import java.util.concurrent.Callable;

/** An application over the JPA fakes; {@code ns} is {@code jakarta} or {@code javax}. */
public final class JpaScenarios {

    private JpaScenarios() {
    }

    /** Runs the body in a Span: the test's Probe begins one here. */
    public static Object traced(Callable<?> body) throws Exception {
        return body.call();
    }

    /** An EntityManager whose operations each run one statement on {@code source}, then throw {@code failure}. */
    public static Object entities(String ns, Object source, RuntimeException failure) {
        return "jakarta".equals(ns) ? JakartaEntities.create(source, failure) : JavaxEntities.create(source, failure);
    }

    public static Object run(String ns, Object entities, String op) {
        return "jakarta".equals(ns) ? JakartaEntities.run(entities, op) : JavaxEntities.run(entities, op);
    }

    /** A statement of the application's own, outside any EntityManager call. */
    public static Object sql(Object source) throws SQLException {
        return JdbcScenarios.run(source, "executeUpdate()", "DELETE FROM t", 1);
    }

    /**
     * Builds a lock exception of the API. {@code kind} is {@code optimistic}, {@code pessimistic} or {@code timeout};
     * {@code constructor} is 0 to 5, one for each of the six constructors.
     */
    public static Object lockException(String ns, String kind, int constructor, Throwable cause)
        throws ReflectiveOperationException {
        // looked up with the loader of this class: the exception is instrumented
        Class<?> type = Class.forName(ns + ".persistence." + lockExceptionName(kind));
        // by the declared types: the cause may be null
        Class<?>[][] parameters = {
            {}, {String.class}, {String.class, Throwable.class}, {Throwable.class},
            {String.class, Throwable.class, Object.class}, {Object.class}};
        Object[][] arguments = {
            {}, {"m"}, {"m", cause}, {cause},
            {"m", cause, "entity"}, {"entity"}};
        return type.getConstructor(parameters[constructor]).newInstance(arguments[constructor]);
    }

    private static String lockExceptionName(String kind) {
        switch (kind) {
            case "optimistic":
                return "OptimisticLockException";
            case "pessimistic":
                return "PessimisticLockException";
            case "timeout":
                return "LockTimeoutException";
            default:
                throw new IllegalArgumentException(kind);
        }
    }

    /** An exception of an application class that extends JPA's; with {@code hostile} its {@code getCause} throws. */
    public static Object applicationLockException(Throwable cause, boolean hostile) {
        return hostile ? new HostileLockException(cause) : new AppLockException(cause);
    }

    private static class AppLockException extends jakarta.persistence.OptimisticLockException {

        AppLockException(Throwable cause) {
            super(cause);
        }
    }

    private static final class HostileLockException extends jakarta.persistence.OptimisticLockException {

        HostileLockException(Throwable cause) {
            super(cause);
        }

        @Override
        public synchronized Throwable getCause() {
            throw new IllegalStateException("no cause for you");
        }
    }
}
