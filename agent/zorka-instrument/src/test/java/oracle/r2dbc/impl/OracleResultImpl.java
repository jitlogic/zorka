package oracle.r2dbc.impl;

import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Result;
import reactor.core.publisher.Flux;

/** Fake of the results: one row, or the error. */
class OracleResultImpl implements Result {
    private final R2dbcException error;

    private OracleResultImpl(R2dbcException error) {
        this.error = error;
    }

    static OracleResultImpl createRows() {
        return new OracleResultImpl(null);
    }

    static OracleResultImpl createErrorResult(R2dbcException r2dbcException) {
        return new ErrorResult(r2dbcException);
    }

    /** As the driver: the error of a batch of bindings does not pass {@link #createErrorResult}. */
    static OracleResultImpl createBatchUpdateErrorResult(R2dbcException r2dbcException) {
        return new ErrorResult(r2dbcException);
    }

    private static final class ErrorResult extends OracleResultImpl {
        private ErrorResult(R2dbcException r2dbcException) {
            super(r2dbcException);
        }
    }

    @Override
    public Flux<Object> map() {
        // create, not just: the application needs a subscription to cancel
        return Flux.<Object>create(rows -> {
            rows.next("row");
            rows.complete();
        }).<Object>handle((row, sink) -> {
            if (error != null) {
                sink.error(error);
            } else {
                sink.next(row);
            }
        });
    }

    @Override
    public Flux<Object> flatMap() {
        return map();
    }
}
