package org.mariadb.r2dbc.message;

/** Fake of the driver's messages from the server. */
public interface ServerMessage {
    default boolean ending() {
        return true;
    }
}
