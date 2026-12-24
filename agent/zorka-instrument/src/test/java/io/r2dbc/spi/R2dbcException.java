package io.r2dbc.spi;

/** Fake of the R2DBC SPI. */
public class R2dbcException extends RuntimeException {
    private final String sqlState;
    private final String sql;

    public R2dbcException(String reason) {
        this(reason, null, null);
    }

    public R2dbcException(String reason, String sqlState, String sql) {
        super(reason);
        this.sqlState = sqlState;
        this.sql = sql;
    }

    public String getSqlState() {
        return sqlState;
    }

    public String getSql() {
        return sql;
    }
}
