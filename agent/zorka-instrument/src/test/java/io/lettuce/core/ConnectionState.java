package io.lettuce.core;

class ConnectionState {

    private volatile int db;

    ConnectionState(int db) {
        this.db = db;
    }
}
