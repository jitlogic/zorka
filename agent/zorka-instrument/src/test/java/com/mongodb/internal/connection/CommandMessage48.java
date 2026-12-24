package com.mongodb.internal.connection;

import com.mongodb.MongoNamespace;
import org.bson.BsonDocument;

/** The fields of {@code CommandMessage} up to driver 5.5. */
public final class CommandMessage48 extends CommandMessage {

    private final MongoNamespace namespace;
    private final BsonDocument command;

    public CommandMessage48(String database, BsonDocument command) {
        this.namespace = new MongoNamespace(database, "$cmd");
        this.command = command;
    }
}
