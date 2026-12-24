package oracle.r2dbc.impl;

import io.r2dbc.spi.Batch;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

import java.util.LinkedList;
import java.util.Queue;

/** Fake of the batch: statements of its own, executed one after the other when it is subscribed to. */
final class OracleBatchImpl implements Batch {
    private final OracleConnectionImpl connection;
    private Queue<OracleStatementImpl> statements = new LinkedList<OracleStatementImpl>();

    OracleBatchImpl(OracleConnectionImpl connection) {
        this.connection = connection;
    }

    @Override
    public Batch add(String sql) {
        statements.add(new OracleStatementImpl(connection, sql));
        return this;
    }

    @Override
    public Flux<OracleResultImpl> execute() {
        Queue<OracleStatementImpl> current = statements;
        statements = new LinkedList<OracleStatementImpl>();
        return new Flux<OracleResultImpl>() {
            @Override
            public void subscribe(CoreSubscriber<? super OracleResultImpl> actual) {
                actual.onSubscribe(new Subscription() {
                    @Override
                    public void request(long n) {
                    }

                    @Override
                    public void cancel() {
                    }
                });
                for (OracleStatementImpl statement : current) {
                    statement.execute().subscribe(new Inner(actual));
                }
            }
        };
    }

    private static final class Inner implements CoreSubscriber<OracleResultImpl> {
        private final CoreSubscriber<? super OracleResultImpl> actual;

        private Inner(CoreSubscriber<? super OracleResultImpl> actual) {
            this.actual = actual;
        }

        @Override
        public void onSubscribe(Subscription s) {
        }

        @Override
        public void onNext(OracleResultImpl result) {
            actual.onNext(result);
        }

        @Override
        public void onError(Throwable t) {
            actual.onError(t);
        }

        @Override
        public void onComplete() {
        }
    }
}
