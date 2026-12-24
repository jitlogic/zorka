package io.asyncer.r2dbc.mysql;

/** Fake of the exchange of one request. */
final class TextQueryExchangeable extends BaseFluxExchangeable {
    private final Query query;

    TextQueryExchangeable(Query query) {
        this.query = query;
    }

    @Override
    public void dispose() {
    }
}
