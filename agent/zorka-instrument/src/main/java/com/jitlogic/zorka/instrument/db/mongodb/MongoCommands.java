/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.instrument.TypeCheck;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What the MongoDB Probes read of the driver's {@code CommandMessage} and {@code InternalStreamConnection}
 * (mongodb-driver-core 4.8 to 5.13), through {@link Dyn}: the name of the command, its collection, database and server.
 * No other key or value of a command is read. No method throws.
 */
final class MongoCommands {

    /**
     * Handshakes, monitoring, authentication and user administration: the commands the driver itself leaves out of
     * its events or redacts there.
     */
    private static final Set<String> SKIPPED = set("hello", "isMaster", "ismaster", "saslStart", "saslContinue",
        "authenticate", "getnonce", "createUser", "updateUser", "copydbgetnonce", "copydbsaslstart", "copydb");

    /** The commands whose first value is the name of a collection. */
    private static final Set<String> COLLECTION_FIRST = set("find", "insert", "update", "delete", "aggregate", "count",
        "distinct", "findAndModify", "mapReduce", "create", "drop", "createIndexes", "dropIndexes", "listIndexes",
        "collMod");

    private static final TypeCheck STRING = TypeCheck.of("org.bson.BsonString");

    private final Dyn dyn;

    MongoCommands(Dyn dyn) {
        this.dyn = dyn;
    }

    /** One command; every field but the operation may be null. */
    static final class Command {
        final String operation;
        final String collection;
        final String namespace;
        final Object host;
        final Object port;

        private Command(String operation, String collection, String namespace, Object host, Object port) {
            this.operation = operation;
            this.collection = collection;
            this.namespace = namespace;
            this.host = host;
            this.port = port;
        }
    }

    /**
     * @param message    {@code CommandMessage}
     * @param connection {@code InternalStreamConnection} that sends it
     * @return the command, or null when it is one of the skipped or has no name that can be read
     */
    Command read(Object message, Object connection) {
        Object command = dyn.get(message, ".command");
        String operation = command instanceof Map ? string(dyn.call(command, "getFirstKey")) : null;
        if (operation == null || SKIPPED.contains(operation)) {
            return null;
        }
        Object namespace = dyn.get(message, ".namespace"); // up to 5.5
        String database = string(namespace != null ? dyn.call(namespace, "getDatabaseName")
            : dyn.get(message, ".database"));
        Object address = address(connection);
        return new Command(operation, collection((Map<?, ?>) command, operation), database, host(address),
            port(address));
    }

    /** The {@code ServerAddress} of a connection or a pool, both of which have a {@code serverId}, or null. */
    Object address(Object holder) {
        return dyn.get(holder, ".serverId", "address");
    }

    /** The host of a {@code ServerAddress} (the path of a Unix socket), or null. */
    Object host(Object address) {
        return dyn.get(address, "host");
    }

    Object port(Object address) {
        return dyn.get(address, "port");
    }

    private String collection(Map<?, ?> command, String operation) {
        String key = "getMore".equals(operation) ? "collection"
            : COLLECTION_FIRST.contains(operation) ? operation : null;
        if (key == null) {
            return null;
        }
        try {
            Object value = command.get(key);
            return STRING.is(value) ? string(dyn.call(value, "getValue")) : null;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static String string(Object value) {
        return value instanceof String ? (String) value : null;
    }

    private static Set<String> set(String... names) {
        return new HashSet<String>(Arrays.asList(names));
    }
}
