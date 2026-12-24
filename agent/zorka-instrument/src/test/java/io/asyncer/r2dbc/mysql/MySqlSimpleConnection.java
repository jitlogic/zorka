package io.asyncer.r2dbc.mysql;

/** Fake of the connection of 1.1.3 to 1.4.3. */
public final class MySqlSimpleConnection extends FakeConnection {
    public MySqlSimpleConnection(boolean prepare) {
        super(false, prepare);
    }
}
