package org.springframework.http;

import org.springframework.util.MimeType;

/** Fake of Spring's {@code MediaType}: a {@link MimeType} (type and subtype); a parsed value loses its parameters. */
public class MediaType extends MimeType {

    public MediaType(String type, String subtype) {
        super(type, subtype);
    }

    public static MediaType valueOf(String value) {
        return parseMediaType(value);
    }

    public static MediaType parseMediaType(String value) {
        int semi = value.indexOf(';');
        String v = (semi >= 0 ? value.substring(0, semi) : value).trim();
        int i = v.indexOf('/');
        return i < 0 ? new MediaType(v, null) : new MediaType(v.substring(0, i), v.substring(i + 1));
    }
}
