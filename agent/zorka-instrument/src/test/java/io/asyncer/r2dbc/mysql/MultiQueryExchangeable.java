package io.asyncer.r2dbc.mysql;

/** Fake of the exchange of one request. */
final class MultiQueryExchangeable extends BaseFluxExchangeable {
    private final java.util.Iterator<String> statements;

    MultiQueryExchangeable(java.util.Iterator<String> statements) {
        this.statements = statements;
    }

    @Override
    public void dispose() {
    }
}
