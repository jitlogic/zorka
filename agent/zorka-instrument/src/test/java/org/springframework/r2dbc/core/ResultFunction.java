package org.springframework.r2dbc.core;

import io.r2dbc.spi.Connection;
import io.r2dbc.spi.Result;
import io.r2dbc.spi.Statement;
import reactor.core.publisher.Flux;

import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/** Fake of spring-r2dbc 6.0 to 7.1: the class and its constructor are package-private there. */
final class ResultFunction implements Function<Connection, Flux<Result>> {

    final Supplier<String> sqlSupplier;
    final BiFunction<Connection, String, Statement> statementFunction;

    ResultFunction(Supplier<String> sqlSupplier, BiFunction<Connection, String, Statement> statementFunction) {
        this.sqlSupplier = sqlSupplier;
        this.statementFunction = statementFunction;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Flux<Result> apply(Connection connection) {
        return (Flux<Result>) statementFunction.apply(connection, sqlSupplier.get()).execute();
    }
}
