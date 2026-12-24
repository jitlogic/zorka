package io.r2dbc.h2;

import io.r2dbc.h2.client.Binding;
import io.r2dbc.h2.client.SessionClient;
import io.r2dbc.spi.Result;
import io.r2dbc.spi.Statement;
import org.h2.command.CommandInterface;
import reactor.core.publisher.Flux;

/** Fake: splits the SQL, and runs each part, once per binding, on the thread that subscribes. */
public final class H2Statement implements Statement {
    private final SessionClient client;
    private final String sql;
    private int bindings;
    private boolean open;

    H2Statement(SessionClient client, String sql) {
        this.client = client;
        this.sql = sql;
    }

    @Override
    public H2Statement add() {
        open = false;
        return this;
    }

    @Override
    public H2Statement bind(int index, Object value) {
        if (!open) {
            bindings++;
            open = true;
        }
        return this;
    }

    @Override
    public H2Statement returnGeneratedValues(String... columns) {
        return this;
    }

    @Override
    public Flux<Result> execute() {
        return run(sql.split(";"));
    }

    Flux<Result> run(String... parts) {
        return Flux.create(sink -> {
            try {
                for (String part : parts) {
                    for (int i = 0; i < Math.max(1, bindings); i++) {
                        CommandInterface command = client.prepareCommand(part.trim(), Binding.EMPTY);
                        if (command.isQuery()) {
                            client.query(command);
                        } else {
                            client.update(command, false);
                        }
                    }
                }
                sink.complete();
            } catch (RuntimeException e) {
                sink.error(e);
            }
        });
    }
}
