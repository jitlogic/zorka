package io.asyncer.r2dbc.mysql.message.server;

/** Fake of an error of the server. */
public final class ErrorMessage implements ServerMessage {
    private final String sqlState;

    public ErrorMessage(String sqlState) {
        this.sqlState = sqlState;
    }

    public String getSqlState() {
        return sqlState;
    }
}
