package org.neo4j.driver.internal.adaptedbolt;

import org.neo4j.bolt.connection.BoltServerAddress;

/** Test stub. */
public class DelegatingBoltConnection implements DriverBoltConnection {

    private final BoltServerAddress address;

    public DelegatingBoltConnection(BoltServerAddress address) {
        this.address = address;
    }

    @Override
    public BoltServerAddress serverAddress() {
        return address;
    }

    /** As the connections of the driver: a package-private class that inherits the public method. */
    public static DriverBoltConnection connection(String host, int port) {
        return new TerminationAwareBoltConnection(new BoltServerAddress(host, port));
    }
}

class TerminationAwareBoltConnection extends DelegatingBoltConnection {

    TerminationAwareBoltConnection(BoltServerAddress address) {
        super(address);
    }
}
