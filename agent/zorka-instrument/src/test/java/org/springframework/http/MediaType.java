package org.springframework.http;

import org.springframework.util.MimeType;

/** Test stub under Spring's name: a {@link MimeType} (type and subtype). */
public class MediaType extends MimeType {

    public MediaType(String type, String subtype) {
        super(type, subtype);
    }

    public static MediaType valueOf(String value) {
        int i = value.indexOf('/');
        return i < 0 ? new MediaType(value, null) : new MediaType(value.substring(0, i), value.substring(i + 1));
    }
}
