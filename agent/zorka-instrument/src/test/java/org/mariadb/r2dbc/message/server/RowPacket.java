package org.mariadb.r2dbc.message.server;

import org.mariadb.r2dbc.message.ServerMessage;

/** Fake of a row. */
public final class RowPacket implements ServerMessage {
    @Override
    public boolean ending() {
        return false;
    }
}
