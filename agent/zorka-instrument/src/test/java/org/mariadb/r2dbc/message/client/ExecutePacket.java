package org.mariadb.r2dbc.message.client;

import org.mariadb.r2dbc.message.ClientMessage;

/** Fake of a message with the SQL. */
public final class ExecutePacket implements ClientMessage {
    private final String sql;

    public ExecutePacket(String sql) {
        this.sql = sql;
    }
}
