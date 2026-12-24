package io.r2dbc.spi;

/** Fake of the R2DBC SPI. */
public interface Connection {
    Statement createStatement(String sql);

    Batch createBatch();
}
