package io.r2dbc.h2;

import io.r2dbc.h2.client.SessionClient;
import io.r2dbc.spi.Connection;

/** Fake of the driver's connection; the constructor asks for the version, as the real one. */
public final class H2Connection implements Connection {
    private final SessionClient client = new SessionClient();

    public H2Connection() {
        client.execute("CALL H2VERSION()");
    }

    @Override
    public H2Statement createStatement(String sql) {
        return new H2Statement(client, sql);
    }

    @Override
    public H2Batch createBatch() {
        return new H2Batch(client);
    }

    public void commitTransaction() {
        client.execute("COMMIT");
    }

    public void validate() {
        client.execute("SELECT CURRENT_TIMESTAMP");
    }
}
