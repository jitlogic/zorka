package com.jitlogic.zico.console;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Map;

/** The {@link Console}'s answer: what the adapter copies into the response of its server. */
public interface ConsoleResponse {

    int status();

    /**
     * What was done, as a label for a timer: {@code ui-page}, ..., {@code static}; in the JSON API {@code search},
     * {@code trace}, {@code span}, {@code tree}, {@code stats}, {@code attrs}, {@code attr-values} or {@code config};
     * or {@code none}.
     */
    String action();

    /** The headers to set, {@code Content-Type} among them unless the status is 304. */
    Map<String, String> headers();

    /**
     * Writes the body, nothing for a 304; the adapter does not call it for {@code HEAD}. A page is rendered only now, on
     * the caller's thread. {@code out} is flushed and stays open.
     */
    void writeTo(OutputStream out) throws IOException;
}
