package com.jitlogic.zorka.instrument.db.jdbc;

/** The open frames of the current thread, for tests of Modules that use JDBC's logical operation. */
public final class JdbcOpFrames {

    private JdbcOpFrames() {
    }

    /** @return see {@code JdbcOpContext.depth} */
    public static int depth(JdbcModule jdbc) {
        return jdbc.opContext().depth();
    }
}
