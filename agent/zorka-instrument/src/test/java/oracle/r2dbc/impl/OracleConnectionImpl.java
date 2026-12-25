package oracle.r2dbc.impl;

import com.example.r2dbcapp.R2dbcScenarios;
import io.r2dbc.spi.Batch;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Statement;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.function.Consumer;

/** Fake of the driver's connection; the test plays the server. */
public final class OracleConnectionImpl implements Connection, R2dbcScenarios.Server {
    /** The statements waiting for the server, which answers with null, an SQLSTATE or {@code row}. */
    final Queue<Consumer<String>> server = new ArrayDeque<Consumer<String>>();
    final String mode;

    /** @param mode empty, or {@code call} */
    public OracleConnectionImpl(String mode) {
        this.mode = mode;
    }

    @Override
    public Statement createStatement(String sql) {
        return R2dbcScenarios.made(new OracleStatementImpl(this, sql));
    }

    @Override
    public Batch createBatch() {
        return new OracleBatchImpl(this);
    }

    /** As the driver: its own statement, made and executed at once. */
    public void setTransactionIsolationLevel(Object level) {
        send("ALTER SESSION SET ISOLATION_LEVEL = SERIALIZABLE");
    }

    @Override
    public boolean server(String step) {
        if (step.equals("done")) {
            server.poll().accept(null);
        } else if (step.startsWith("error:")) {
            server.poll().accept(step.substring(6));
        } else if (step.equals("row")) {
            server.peek().accept("row"); // the statement stays open and waits on
        } else if (step.equals("stray")) {
            OracleResultImpl.createErrorResult(new R2dbcException("other", "99999", "SELECT other"));
        } else if (step.equals("internal")) {
            setTransactionIsolationLevel(null);
            send("SELECT 1 FROM sys.dual");
        } else {
            return false;
        }
        return true;
    }

    private void send(String sql) {
        ((OracleStatementImpl) createStatement(sql)).execute().subscribe(new CoreSubscriber<Object>() {
            @Override
            public void onSubscribe(Subscription s) {
            }

            @Override
            public void onNext(Object result) {
            }

            @Override
            public void onError(Throwable t) {
            }

            @Override
            public void onComplete() {
            }
        });
    }
}
