package oracle.r2dbc.impl;

import com.example.r2dbcapp.R2dbcScenarios;
import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Statement;
import oracle.jdbc.driver.OracleCallableStatementWrapper;
import oracle.jdbc.driver.OraclePreparedStatementWrapper;
import org.reactivestreams.Publisher;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

import java.util.LinkedList;
import java.util.Queue;

/** Fake of the statement: the JDBC statement is made and executed when the results are subscribed to. */
final class OracleStatementImpl implements Statement {
    private final OracleConnectionImpl connection;
    private final String sql;
    private Queue<Object> batch = new LinkedList<Object>();

    OracleStatementImpl(OracleConnectionImpl connection, String sql) {
        this.connection = connection;
        this.sql = sql;
    }

    @Override
    public Statement add() {
        batch.add(new Object());
        return this;
    }

    @Override
    public Statement bind(int index, Object value) {
        return this;
    }

    @Override
    public Statement returnGeneratedValues(String... columns) {
        return this;
    }

    @Override
    public Flux<OracleResultImpl> execute() {
        boolean added = !batch.isEmpty();
        batch = new LinkedList<Object>();
        return R2dbcScenarios.made(new Flux<OracleResultImpl>() {
            @Override
            public void subscribe(CoreSubscriber<? super OracleResultImpl> actual) {
                ((Flux<OracleResultImpl>) new JdbcStatement(connection.mode.equals("call") ? new OracleCallableStatementWrapper()
                    : new OraclePreparedStatementWrapper(), added).execute()).subscribe(actual);
            }
        });
    }

    private class JdbcStatement {
        private final OraclePreparedStatementWrapper preparedStatement;

        /** True for more than one binding: the driver's {@code JdbcBatch}. */
        private final boolean added;

        private JdbcStatement(OraclePreparedStatementWrapper preparedStatement, boolean added) {
            this.preparedStatement = preparedStatement;
            this.added = added;
        }

        final Publisher<OracleResultImpl> execute() {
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
                    connection.server.add(error -> {
                        if ("row".equals(error)) {
                            actual.onNext(R2dbcScenarios.made(OracleResultImpl.createRows()));
                            return;
                        }
                        actual.onNext(R2dbcScenarios.made(error == null ? OracleResultImpl.createRows()
                            : added ? OracleResultImpl.createBatchUpdateErrorResult(new R2dbcException("failed", error, null))
                            : OracleResultImpl.createErrorResult(new R2dbcException("failed", error, sql))));
                        actual.onComplete();
                        preparedStatement.close();
                    });
                }
            };
        }
    }
}
