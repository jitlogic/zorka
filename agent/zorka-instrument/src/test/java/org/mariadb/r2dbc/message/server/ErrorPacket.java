package org.mariadb.r2dbc.message.server;

import org.mariadb.r2dbc.message.ServerMessage;

/** Fake of an error of the server. */
public final class ErrorPacket implements ServerMessage {
    private final String sqlState;

    public ErrorPacket(String sqlState) {
        this.sqlState = sqlState;
    }

    public String sqlState() {
        return sqlState;
    }
}
