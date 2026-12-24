package com.example.mybatisapp;

import org.apache.ibatis.executor.BaseExecutor;
import org.apache.ibatis.executor.CachingExecutor;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.RowBounds;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.Callable;

/** The application of the MyBatis tests; called through {@code TransformingLoader.call} with JDK types only. */
public final class MybatisScenarios {

    private MybatisScenarios() {
    }

    /**
     * @param kind {@code base}; {@code cached} (a caching executor around it); {@code hit} (the same with a cached,
     *             empty result); {@code proxied} (a plugin proxy around the caching one)
     * @param work what a statement does
     */
    public static Object executor(String kind, Callable<?> work) {
        Executor base = new BaseExecutor(work);
        if ("base".equals(kind)) {
            return base;
        }
        Executor caching = new CachingExecutor(base, "hit".equals(kind) ? java.util.Collections.emptyList() : null);
        return "proxied".equals(kind) ? plugin(caching) : caching;
    }

    /** As MyBatis's {@code Plugin.wrap}. */
    private static Executor plugin(Executor target) {
        InvocationHandler handler = (proxy, method, args) -> {
            try {
                return method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getTargetException();
            }
        };
        return (Executor) Proxy.newProxyInstance(Executor.class.getClassLoader(), new Class<?>[]{Executor.class},
            handler);
    }

    public static Object statement(String id) {
        return new MappedStatement(id, null);
    }

    /** A mapped statement whose id cannot be read. */
    public static Object brokenStatement(RuntimeException failure) {
        return new MappedStatement(null, failure);
    }

    /** @param method {@code update}, {@code query} (4 arguments) or {@code queryCursor} */
    public static Object call(Object executor, String method, Object statement) throws SQLException {
        Executor e = (Executor) executor;
        MappedStatement ms = (MappedStatement) statement;
        switch (method) {
            case "update":
                return e.update(ms, null);
            case "query":
                List<Object> ret = e.query(ms, null, new RowBounds(), null);
                return ret;
            case "queryCursor":
                return e.queryCursor(ms, null, new RowBounds());
            default:
                throw new IllegalArgumentException(method);
        }
    }
}
