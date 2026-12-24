package io.r2dbc.spi;

import org.reactivestreams.Publisher;

/** Fake of the R2DBC SPI. */
public interface Batch {
    Batch add(String sql);

    Publisher<? extends Result> execute();
}
