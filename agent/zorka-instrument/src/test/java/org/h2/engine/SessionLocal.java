package org.h2.engine;

import org.h2.command.Command;
import org.h2.command.CommandInterface;

/** Fake of H2. */
public final class SessionLocal {
    private final Database database = new Database();

    public Database getDatabase() {
        return database;
    }

    public CommandInterface prepareCommand(String sql) {
        if (sql.startsWith("BAD")) {
            throw new IllegalArgumentException("syntax: " + sql);
        }
        return new Command(sql);
    }
}
