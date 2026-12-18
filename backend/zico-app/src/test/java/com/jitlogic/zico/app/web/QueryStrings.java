package com.jitlogic.zico.app.web;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

/** Decodes a query string the way a servlet container does ({@code +} is a space). */
public final class QueryStrings {

    private QueryStrings() {
    }

    public static MultiValueMap<String, String> decode(String query) {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        if (query.isEmpty()) {
            return params;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            params.add(URLDecoder.decode(key, StandardCharsets.UTF_8), URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return params;
    }
}
