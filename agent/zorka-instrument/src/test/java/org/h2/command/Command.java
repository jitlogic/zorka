package org.h2.command;

/** Fake of H2: the SQL is a private field. */
public class Command implements CommandInterface {
    private final String sql;

    public Command(String sql) {
        this.sql = sql;
    }

    @Override
    public boolean isQuery() {
        return sql.startsWith("SELECT") || sql.startsWith("CALL");
    }

    /** Runs it. */
    public Object run() {
        if (sql.contains("fails")) {
            throw new IllegalStateException("failed: " + sql);
        }
        return sql;
    }
}
