package io.r2dbc.h2.client;

import io.r2dbc.spi.R2dbcBadGrammarException;
import org.h2.command.Command;
import org.h2.command.CommandInterface;
import org.h2.engine.SessionLocal;

/** Fake with the members of 1.0 and 1.1. */
public final class SessionClient {
    private final SessionLocal session = new SessionLocal();

    public CommandInterface prepareCommand(String sql, Binding binding) {
        return createCommand(sql, binding);
    }

    private CommandInterface createCommand(String sql, Binding binding) {
        try {
            return session.prepareCommand(sql);
        } catch (IllegalArgumentException e) {
            throw new R2dbcBadGrammarException(e.getMessage());
        }
    }

    public Object query(CommandInterface command) {
        return ((Command) command).run();
    }

    public Object update(CommandInterface command, Object generatedColumns) {
        return ((Command) command).run();
    }

    /** What the driver runs for itself. */
    public void execute(String sql) {
        CommandInterface command = session.prepareCommand(sql);
        if (command.isQuery()) {
            query(command);
        } else {
            update(command, null);
        }
    }
}
