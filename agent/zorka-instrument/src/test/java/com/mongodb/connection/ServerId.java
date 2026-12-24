package com.mongodb.connection;

import com.mongodb.ServerAddress;

/** Test stub named as the driver's id of a server. */
public final class ServerId {

    private final ServerAddress address;

    public ServerId(ServerAddress address) {
        this.address = address;
    }

    public ServerAddress getAddress() {
        return address;
    }
}
