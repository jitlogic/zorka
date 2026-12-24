package io.asyncer.r2dbc.mysql;

/** Fake of the connection of 1.0.6. */
public final class MySqlConnection extends FakeConnection {
    public MySqlConnection(boolean prepare) {
        super(true, prepare);
    }
}
