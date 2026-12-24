package com.example.springjdbcapp;

import com.jitlogic.zorka.instrument.db.jdbc.fake.JdbcScenarios;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.DefaultJdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.SQLException;
import java.util.function.Supplier;

/** An application over the spring-jdbc fakes. Every call runs one statement on {@code source}. */
public final class SpringJdbcScenarios {

    private SpringJdbcScenarios() {
    }

    /** A statement of the application's own, outside any Spring call. @return the given result */
    public static Object sql(Object source, Object result) {
        try {
            JdbcScenarios.run(source, "executeUpdate()", "DELETE FROM t", 1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return result;
    }

    /** One statement, then {@code failure} when not null; else {@code method} is the result. */
    private static Supplier<Object> work(Object source, String method, RuntimeException failure) {
        return () -> {
            sql(source, null);
            if (failure != null) {
                throw failure;
            }
            return method;
        };
    }

    /**
     * Calls one API method: {@code api} is {@code JdbcTemplate}, {@code NamedParameterJdbcTemplate} or
     * {@code JdbcClient}; of the client a method is named by the chain from {@code sql()}.
     */
    public static Object run(String api, String method, Object source, RuntimeException failure) {
        Supplier<Object> work = work(source, method, failure);
        if ("JdbcTemplate".equals(api)) {
            return jdbcTemplate(new JdbcTemplate(), method, work);
        }
        if ("NamedParameterJdbcTemplate".equals(api)) {
            return namedTemplate(new NamedParameterJdbcTemplate(), method, work);
        }
        return client(new DefaultJdbcClient(), method, work);
    }

    /** A template call whose work, after its own statement, calls another template and runs a statement again. */
    public static Object callback(Object source) {
        JdbcTemplate inner = new JdbcTemplate();
        return new NamedParameterJdbcTemplate().query(() -> {
            inner.update(work(source, "update", null));
            return sql(source, "query");
        });
    }

    private static Object jdbcTemplate(JdbcOperations t, String method, Supplier<Object> work) {
        switch (method) {
            case "batchUpdate":
                return t.batchUpdate(work);
            case "call":
                return t.call(work);
            case "execute":
                return t.execute(work);
            case "query":
                return t.query(work);
            case "queryForList":
                return t.queryForList(work);
            case "queryForMap":
                return t.queryForMap(work);
            case "queryForObject":
                return t.queryForObject(work);
            case "queryForRowSet":
                return t.queryForRowSet(work);
            case "queryForStream":
                return t.queryForStream(work);
            case "update":
                return t.update(work);
            default:
                throw new IllegalArgumentException(method);
        }
    }

    private static Object namedTemplate(NamedParameterJdbcOperations t, String method, Supplier<Object> work) {
        switch (method) {
            case "batchUpdate":
                return t.batchUpdate(work);
            case "execute":
                return t.execute(work);
            case "query":
                return t.query(work);
            case "queryForList":
                return t.queryForList(work);
            case "queryForMap":
                return t.queryForMap(work);
            case "queryForObject":
                return t.queryForObject(work);
            case "queryForRowSet":
                return t.queryForRowSet(work);
            case "queryForStream":
                return t.queryForStream(work);
            case "update":
                return t.update(work);
            default:
                throw new IllegalArgumentException(method);
        }
    }

    private static Object client(JdbcClient client, String chain, Supplier<Object> work) {
        JdbcClient.StatementSpec spec = client.sql(work);
        switch (chain) {
            case "query(extractor)":
                return spec.query(new StringBuilder());
            case "update":
                return spec.update();
            case "batch.update":
                return spec.batch().update();
            case "listOfRows":
                return spec.query().listOfRows();
            case "rowSet":
                return spec.query().rowSet();
            case "singleColumn":
                return spec.query().singleColumn();
            case "singleRow":
                return spec.query().singleRow();
            case "singleValue":
                return spec.query().singleValue();
            case "optionalValue":
                return spec.query().optionalValue();
            case "list":
                return spec.query(String.class).list();
            case "stream":
                return spec.query(String.class).stream();
            case "single":
                return spec.query(String.class).single();
            case "optional":
                return spec.query(String.class).optional();
            case "set":
                return spec.query(String.class).set();
            default:
                throw new IllegalArgumentException(chain);
        }
    }
}
