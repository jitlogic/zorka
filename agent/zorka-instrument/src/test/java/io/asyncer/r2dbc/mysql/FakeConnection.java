package io.asyncer.r2dbc.mysql;

import com.example.r2dbcapp.R2dbcScenarios;
import io.asyncer.r2dbc.mysql.client.ReactorNettyClient;
import io.asyncer.r2dbc.mysql.message.server.CompleteMessage;
import io.asyncer.r2dbc.mysql.message.server.ErrorMessage;
import io.asyncer.r2dbc.mysql.message.server.RowMessage;
import io.asyncer.r2dbc.mysql.message.server.ServerMessage;
import io.r2dbc.spi.Batch;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Statement;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

/** What both connection classes of the fake do; the test plays the server. */
abstract class FakeConnection implements Connection, R2dbcScenarios.Server {
    private final ReactorNettyClient client = new ReactorNettyClient();
    private final boolean old;
    private final boolean prepare;

    FakeConnection(boolean old, boolean prepare) {
        this.old = old;
        this.prepare = prepare;
    }

    @Override
    public Statement createStatement(String sql) {
        return R2dbcScenarios.made(new MySqlStatement(client, sql, prepare, old));
    }

    @Override
    public Batch createBatch() {
        return new MySqlBatch(client, old);
    }

    private static class Ignored<T> implements CoreSubscriber<T> {
        @Override
        public void onSubscribe(Subscription s) {
        }

        @Override
        public void onNext(T t) {
        }

        @Override
        public void onError(Throwable t) {
        }

        @Override
        public void onComplete() {
        }
    }

    @Override
    public boolean server(String step) {
        if (step.equals("row")) {
            client.receive(new RowMessage());
        } else if (step.equals("done")) {
            client.receive(new CompleteMessage());
        } else if (step.startsWith("error:")) {
            client.receive(new ErrorMessage(step.substring(6)));
        } else if (step.equals("lost")) {
            client.lose(new R2dbcException("lost"));
        } else if (step.equals("commit")) {
            client.exchange(new TransactionBatchExchangeable()).subscribe(new Ignored<ServerMessage>());
        } else if (step.startsWith("internal:")) {
            // a statement the driver makes itself, not through createStatement
            new MySqlStatement(client, step.substring(9), prepare, false).execute().subscribe(new Ignored<MySqlResult>() {
                @Override
                public void onNext(MySqlResult result) {
                    result.map().subscribe(new Ignored<Object>());
                }
            });
        } else {
            return false;
        }
        return true;
    }
}
