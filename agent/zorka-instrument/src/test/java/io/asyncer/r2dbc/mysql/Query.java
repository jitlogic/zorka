package io.asyncer.r2dbc.mysql;

/** Fake of a parsed statement with parameters. */
final class Query {
    private final String sql;

    Query(String sql) {
        this.sql = sql;
    }
}
