package org.springframework.http.codec.json;

import java.util.Collections;
import java.util.Map;

/** Fake of spring-web's {@code Jackson2JsonEncoder}. */
public class Jackson2JsonEncoder extends AbstractJackson2Encoder {

    public Jackson2JsonEncoder() {
        this(Collections.<String, Object>emptyMap());
    }

    /** @param context entries of the Reactor context the encoding runs in */
    public Jackson2JsonEncoder(Map<String, Object> context) {
        super(context);
    }
}
