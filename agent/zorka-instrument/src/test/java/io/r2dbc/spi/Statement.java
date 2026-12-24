package io.r2dbc.spi;

import org.reactivestreams.Publisher;

/** Fake of the R2DBC SPI. */
public interface Statement {
    Statement add();

    Statement bind(int index, Object value);

    Statement returnGeneratedValues(String... columns);

    Publisher<? extends Result> execute();
}
