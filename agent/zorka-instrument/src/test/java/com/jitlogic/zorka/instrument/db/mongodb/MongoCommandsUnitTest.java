package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.core.dyn.DynImpl;
import com.mongodb.ServerAddress;
import com.mongodb.connection.ServerId;
import com.mongodb.internal.connection.CommandMessage48;
import com.mongodb.internal.connection.CommandMessage513;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** What {@link MongoCommands} reads of the driver's messages and connections, in both shapes of the message. */
public class MongoCommandsUnitTest {

    /** Stands for {@code InternalStreamConnection}: the field that is read. */
    @SuppressWarnings("unused")
    private static final class Connection {
        private final Object serverId;

        Connection(Object serverId) {
            this.serverId = serverId;
        }
    }

    private static final Connection CONNECTION = new Connection(new ServerId(new ServerAddress("mongo-1", 27017)));

    private final MongoCommands commands = new MongoCommands(DynImpl.instance());

    private MongoCommands.Command read(BsonDocument command) {
        return commands.read(new CommandMessage513("shop", command), CONNECTION);
    }

    private static BsonDocument command(String name, String value) {
        return new BsonDocument().append(name, value);
    }

    @Test
    public void bothMessageShapesNameTheOperationItsCollectionDatabaseAndServer() {
        BsonDocument find = command("find", "items");
        for (Object message : new Object[] {new CommandMessage48("shop", find), new CommandMessage513("shop", find)}) {
            MongoCommands.Command c = commands.read(message, CONNECTION);

            assertEquals("find", c.operation);
            assertEquals("items", c.collection);
            assertEquals("shop", c.namespace);
            assertEquals("mongo-1", c.host);
            assertEquals(27017, c.port);
        }
    }

    @Test
    public void everyCollectionCommandNamesItsCollection() {
        for (String name : new String[] {"find", "insert", "update", "delete", "aggregate", "count", "distinct",
            "findAndModify", "mapReduce", "create", "drop", "createIndexes", "dropIndexes", "listIndexes", "collMod"}) {
            assertEquals(name, "items", read(command(name, "items")).collection);
        }
    }

    @Test
    public void getMoreNamesTheCollectionInAKeyOfItsOwn() {
        BsonDocument more = new BsonDocument().append("getMore", new BsonInt32(7)).append("collection", "items");

        assertEquals("getMore", read(more).operation);
        assertEquals("items", read(more).collection);
    }

    @Test
    public void onlyAStringIsACollection() {
        MongoCommands.Command c = read(new BsonDocument().append("aggregate", new BsonInt32(1)));

        assertEquals("aggregate", c.operation);
        assertNull(c.collection);
    }

    @Test
    public void theValueOfAnyOtherCommandIsNotRead() {
        BsonDocument custom = command("custom", "s3cret");

        assertEquals("custom", read(custom).operation);
        assertNull(read(custom).collection);
        assertEquals(Collections.emptyList(), custom.asked());
    }

    @Test
    public void noOtherKeyOfACommandIsAskedFor() {
        BsonDocument find = command("find", "items").append("filter", "s3cret").append("collection", "s3cret");
        read(find);
        assertEquals(Collections.singletonList("find"), find.asked());

        BsonDocument more = command("getMore", "s3cret").append("collection", "items").append("comment", "s3cret");
        read(more);
        assertEquals(Collections.singletonList("collection"), more.asked());
    }

    @Test
    public void handshakesAuthenticationAndUserCommandsAreSkipped() {
        for (String name : Arrays.asList("hello", "isMaster", "ismaster", "saslStart", "saslContinue", "authenticate",
            "getnonce", "createUser", "updateUser", "copydbgetnonce", "copydbsaslstart", "copydb")) {
            assertNull(name, read(command(name, "x")));
        }
        assertNotNull(read(command("ping", "x")));
    }

    @Test
    public void aCommandWithoutANameIsNotRead() {
        assertNull(commands.read(null, CONNECTION));
        assertNull(commands.read("not a message", CONNECTION));
        assertNull(read(null));
        assertNull(read(new BsonDocument()));
    }

    @Test
    public void whatCannotBeReadIsLeftOut() {
        MongoCommands.Command c = commands.read(new CommandMessage513(null, command("find", "items")),
            new Connection("not a server id"));

        assertEquals("find", c.operation);
        assertNull(c.namespace);
        assertNull(c.host);
        assertNull(c.port);
        assertNull(commands.read(new CommandMessage513("shop", command("find", "items")), null).host);
    }
}
