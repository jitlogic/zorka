package org.mariadb.r2dbc;

import com.example.r2dbcapp.R2dbcScenarios;
import io.r2dbc.spi.Batch;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Statement;
import org.mariadb.r2dbc.client.Client;
import org.mariadb.r2dbc.client.DecoderState;
import org.mariadb.r2dbc.client.FailoverClient;
import org.mariadb.r2dbc.client.SimpleClient;
import org.mariadb.r2dbc.message.ClientMessage;
import org.mariadb.r2dbc.message.client.PingPacket;
import org.mariadb.r2dbc.message.client.QueryPacket;
import org.mariadb.r2dbc.message.server.ErrorPacket;
import org.mariadb.r2dbc.message.server.OkPacket;
import org.mariadb.r2dbc.message.server.RowPacket;
import org.mariadb.r2dbc.message.ServerMessage;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

/** Fake of the driver's connection; the test plays the server. */
public final class MariadbConnection implements Connection, R2dbcScenarios.Server {
    private final SimpleClient server = new SimpleClient();
    private final Client client;
    private final MariadbConnectionConfiguration configuration = new MariadbConnectionConfiguration();
    private final boolean multiQueries;
    private final boolean prepare;

    /** @param mode empty, or {@code failover}, {@code multi} or {@code prepare} */
    public MariadbConnection(String mode) {
        this.client = mode.equals("failover") ? new FailoverClient(server) : server;
        this.multiQueries = mode.equals("multi");
        this.prepare = mode.equals("prepare");
    }

    @Override
    public Statement createStatement(String sql) {
        return R2dbcScenarios.made(new MariadbStatement(client, sql, prepare));
    }

    @Override
    public Batch createBatch() {
        return new MariadbBatch(client, multiQueries);
    }

    @Override
    public boolean server(String step) {
        if (step.equals("row")) {
            server.receive(new RowPacket());
        } else if (step.equals("done")) {
            server.receive(new OkPacket());
        } else if (step.startsWith("error:")) {
            server.receive(new ErrorPacket(step.substring(6)));
        } else if (step.equals("lost")) {
            server.lose(new R2dbcException("lost"));
        } else if (step.equals("direct")) {
            server.direct("COMMIT").subscribe(new Ignored());
        } else if (step.equals("handshake")) {
            server.receive(DecoderState.INIT_HANDSHAKE).subscribe(new Ignored());
        } else if (step.equals("internal")) {
            send(new QueryPacket("BEGIN"));
            send(new PingPacket());
            server.direct("COMMIT").subscribe(new Ignored());
        } else {
            return false;
        }
        return true;
    }

    private void send(ClientMessage message) {
        client.sendCommand(message, DecoderState.QUERY_RESPONSE, null, true).subscribe(new Ignored());
    }

    private static final class Ignored implements CoreSubscriber<ServerMessage> {
        @Override
        public void onSubscribe(Subscription s) {
        }

        @Override
        public void onNext(ServerMessage message) {
        }

        @Override
        public void onError(Throwable t) {
        }

        @Override
        public void onComplete() {
        }
    }
}
