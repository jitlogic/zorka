package com.example.springdataapp;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.data.jdbc.core.JdbcAggregateTemplate;
import org.springframework.data.relational.core.query.Query;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

/** Data JDBC aggregate operations over the fake template. */
public final class AggregateScenarios {

    /** An aggregate root. */
    public static final class Item {
    }

    private AggregateScenarios() {
    }

    /** An {@code Iterable} nobody but the application may iterate. */
    private static final class Untouchable implements Iterable<Object> {
        @Override
        public Iterator<Object> iterator() {
            throw new AssertionError("iterated");
        }
    }

    /** @return the signatures of all methods of the operations interface: name and simple parameter type names */
    public static List<String> signatures() {
        List<String> ret = new ArrayList<String>();
        for (Method m : JdbcAggregateOperations.class.getMethods()) {
            ret.add(signature(m));
        }
        return ret;
    }

    private static String signature(Method m) {
        StringBuilder sb = new StringBuilder(m.getName());
        for (Class<?> p : m.getParameterTypes()) {
            sb.append(' ').append(p.getSimpleName());
        }
        return sb.toString();
    }

    /** Runs the operation of a signature of {@link #signatures}. */
    public static Object run(String signature, Runnable work) throws Exception {
        for (Method m : JdbcAggregateOperations.class.getMethods()) {
            if (signature(m).equals(signature)) {
                Object[] args = new Object[m.getParameterTypes().length];
                for (int i = 0; i < args.length; i++) {
                    args[i] = argument(m.getParameterTypes()[i], args.length);
                }
                try {
                    return m.invoke(new JdbcAggregateTemplate(work), args);
                } catch (InvocationTargetException e) {
                    throw e.getCause() instanceof RuntimeException ? (RuntimeException) e.getCause() : e;
                }
            }
        }
        throw new IllegalArgumentException(signature);
    }

    private static Object argument(Class<?> type, int count) {
        if (type == Class.class) {
            return Item.class;
        }
        if (type == Iterable.class) {
            return new Untouchable();
        }
        if (type == Query.class) {
            return new Query();
        }
        if (type == Sort.class) {
            return new Sort();
        }
        if (type == Pageable.class) {
            return new Pageable() { };
        }
        return count == 1 ? new Item() : (Object) 7L; // an entity, or an id
    }

    /** Saves {@code n} entities with {@code saveAll}, which calls {@code save}. */
    public static Object saveAll(int n, Runnable work) {
        Item[] items = new Item[n];
        Arrays.setAll(items, i -> new Item());
        return new JdbcAggregateTemplate(work).saveAll(Arrays.asList(items));
    }
}
