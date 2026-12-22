package org.springframework.http.codec.json;

import org.springframework.http.codec.AbstractJacksonEncoder;

import java.util.Collections;
import java.util.Map;

/** Fake of spring-web's {@code JacksonJsonEncoder}. */
public class JacksonJsonEncoder extends AbstractJacksonEncoder {

    public JacksonJsonEncoder() {
        this(Collections.<String, Object>emptyMap());
    }

    /** @param context entries of the Reactor context the encoding runs in */
    public JacksonJsonEncoder(Map<String, Object> context) {
        super(context);
    }
}
