package org.mariadb.r2dbc.util;

/** Fake of a parsed statement. */
public final class ClientParser {
    private final String sql;

    public ClientParser(String sql) {
        this.sql = sql;
    }
}
