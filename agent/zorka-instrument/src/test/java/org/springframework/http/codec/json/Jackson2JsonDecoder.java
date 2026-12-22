package org.springframework.http.codec.json;

import java.util.Collections;
import java.util.Map;

/** Fake of spring-web's {@code Jackson2JsonDecoder}. */
public class Jackson2JsonDecoder extends AbstractJackson2Decoder {

    public Jackson2JsonDecoder() {
        this(Collections.<String, Object>emptyMap());
    }

    /** @param context entries of the Reactor context the decoding runs in */
    public Jackson2JsonDecoder(Map<String, Object> context) {
        super(context);
    }
}
