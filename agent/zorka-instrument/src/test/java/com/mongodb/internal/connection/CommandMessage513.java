package com.mongodb.internal.connection;

import org.bson.BsonDocument;

/** The fields of {@code CommandMessage} since driver 5.6. */
public final class CommandMessage513 extends CommandMessage {

    private final String database;
    private final BsonDocument command;

    public CommandMessage513(String database, BsonDocument command) {
        this.database = database;
        this.command = command;
    }
}
