package org.mariadb.r2dbc.message.client;

import org.mariadb.r2dbc.message.ClientMessage;

import org.mariadb.r2dbc.util.ClientParser;

/** Fake of the text message of a statement with parameters. */
public final class QueryWithParametersPacket implements ClientMessage {
    private final ClientParser parser;

    public QueryWithParametersPacket(String sql) {
        this.parser = new ClientParser(sql);
    }
}
