package org.springframework.data.r2dbc.core;

import io.r2dbc.spi.Connection;
import io.r2dbc.spi.Result;
import org.springframework.data.relational.core.query.Query;
import org.springframework.data.relational.core.query.Update;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Flux;

import java.util.function.Function;
import java.util.function.Supplier;

/** Fake of Spring Data R2DBC: queries make their {@code ResultFunction} at once, an insert at subscription. */
public class R2dbcEntityTemplate {

    public Function<Connection, Flux<Result>> select(Query query, Class<?> entityClass) {
        if (query == null) {
            throw new IllegalArgumentException("no query");
        }
        return DatabaseClient.fetch("SELECT * FROM item");
    }

    public Function<Connection, Flux<Result>> update(Query query, Update update, Class<?> entityClass) {
        return DatabaseClient.fetch("UPDATE item SET v = 1");
    }

    public Function<Connection, Flux<Result>> delete(Query query, Class<?> entityClass) {
        return DatabaseClient.fetch("DELETE FROM item WHERE id = 1");
    }

    /** Unlike an insert, it makes its query at once. */
    public Function<Connection, Flux<Result>> delete(Object entity) {
        return delete(new Query(), entity.getClass());
    }

    /** @return the function, made when it is asked for */
    public Supplier<Function<Connection, Flux<Result>>> insert(Object entity) {
        return () -> DatabaseClient.fetch("INSERT INTO item VALUES (1)");
    }
}
