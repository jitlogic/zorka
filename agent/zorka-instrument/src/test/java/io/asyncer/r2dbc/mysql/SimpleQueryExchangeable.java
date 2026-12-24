package io.asyncer.r2dbc.mysql;

/** Fake of the exchange of one request. */
final class SimpleQueryExchangeable extends BaseFluxExchangeable {
    private final String sql;

    SimpleQueryExchangeable(String sql) {
        this.sql = sql;
    }

    @Override
    public void dispose() {
    }
}
