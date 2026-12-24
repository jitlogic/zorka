package io.r2dbc.mssql;

import com.example.r2dbcapp.R2dbcScenarios;
import io.r2dbc.mssql.client.Client;
import io.r2dbc.mssql.codec.Codecs;
import io.r2dbc.mssql.message.token.DoneToken;
import io.r2dbc.mssql.message.token.ErrorToken;
import io.r2dbc.mssql.message.token.RowToken;
import io.r2dbc.spi.Batch;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Statement;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

/** Fake of the driver's connection; the test plays the server. */
public final class MssqlConnection implements Connection, R2dbcScenarios.Server {
    private final Client client = new Client();
    private final ConnectionOptions connectionOptions;
    private final String mode;

    /**
     * @param old  true for the configuration of 1.0.2
     * @param mode empty, or {@code cursor} or {@code prepared}
     */
    public MssqlConnection(boolean old, String mode) {
        MssqlConnectionConfiguration configuration = new MssqlConnectionConfiguration();
        this.connectionOptions = old ? configuration.toConnectionOptions()
            : configuration.toConnectionOptions(new Codecs());
        this.mode = mode;
    }

    @Override
    public Statement createStatement(String sql) {
        return R2dbcScenarios.made(new MssqlStatement(client, sql, mode));
    }

    @Override
    public Batch createBatch() {
        return new MssqlBatch(client);
    }

    @Override
    public boolean server(String step) {
        if (step.equals("row")) {
            client.receive(new RowToken());
        } else if (step.equals("done")) {
            client.receive(new DoneToken());
        } else if (step.startsWith("error:")) {
            client.receive(new ErrorToken(Long.parseLong(step.substring(6))));
        } else if (step.equals("lost")) {
            client.lose(new R2dbcException("lost"));
        } else if (step.equals("cursor-complete")) {
            RpcQueryMessageFlow.CURSORS.poll().run();
        } else if (step.equals("internal")) {
            QueryMessageFlow.exchange(client, "IF @@TRANCOUNT = 0 BEGIN TRANSACTION").subscribe(
                new CoreSubscriber<Object>() {
                    @Override
                    public void onSubscribe(Subscription s) {
                    }

                    @Override
                    public void onNext(Object message) {
                    }

                    @Override
                    public void onError(Throwable t) {
                    }

                    @Override
                    public void onComplete() {
                    }
                });
        } else {
            return false;
        }
        return true;
    }
}
