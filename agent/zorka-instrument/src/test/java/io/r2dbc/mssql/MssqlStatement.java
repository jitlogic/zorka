package io.r2dbc.mssql;

import com.example.r2dbcapp.R2dbcScenarios;
import io.r2dbc.mssql.client.Client;
import io.r2dbc.mssql.codec.Codecs;
import io.r2dbc.mssql.message.Message;
import io.r2dbc.spi.Statement;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Fake of the statements: each flow of the driver for one of the modes. */
final class MssqlStatement implements Statement {
    private final Client client;
    private final String sql;
    private final String mode;
    private int bindings;
    private String generated;

    MssqlStatement(Client client, String sql, String mode) {
        this.client = client;
        this.sql = sql;
        this.mode = mode;
    }

    @Override
    public Statement add() {
        return this;
    }

    @Override
    public Statement bind(int index, Object value) {
        bindings++;
        return this;
    }

    @Override
    public Statement returnGeneratedValues(String... columns) {
        this.generated = columns[0];
        return this;
    }

    @Override
    public Flux<MssqlResult> execute() {
        String sent = generated == null ? sql : sql + " SELECT SCOPE_IDENTITY() AS GeneratedKeys";
        List<Supplier<Flux<Message>>> exchanges = new ArrayList<Supplier<Flux<Message>>>();
        if (bindings == 0) {
            exchanges.add(mode.equals("cursor")
                ? () -> RpcQueryMessageFlow.exchange(client, new Codecs(), sql, 10)
                : () -> QueryMessageFlow.exchange(client, sent));
        }
        for (int i = 0; i < bindings; i++) {
            exchanges.add(mode.equals("prepared")
                ? () -> RpcQueryMessageFlow.exchange(new PreparedStatementCache(), client, new Codecs(), sent,
                    new Binding(), 10)
                : () -> RpcQueryMessageFlow.exchange(client, sent, new Binding()));
        }
        return R2dbcScenarios.made(new Results(exchanges));
    }
}
