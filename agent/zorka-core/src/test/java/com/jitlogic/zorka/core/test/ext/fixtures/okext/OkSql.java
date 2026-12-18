package com.jitlogic.zorka.core.test.ext.fixtures.okext;

import java.util.function.Supplier;

/** Links against {@code java.sql}, which lives outside the bootstrap loader on JDK 9+. */
public class OkSql implements Supplier<String> {

    @Override
    public String get() {
        return java.sql.Connection.class.getName();
    }
}
