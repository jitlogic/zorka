package org.springframework.util;

/**
 * Fake of Spring's {@code MimeType}: type and subtype, with the public {@code (String, String)} constructor. A value
 * without {@code /} stands for a mime string Spring would not parse (an entry named after a header).
 */
public class MimeType {
    private final String type;
    private final String subtype;

    public MimeType(String type, String subtype) {
        this.type = type;
        this.subtype = subtype;
    }

    public String getType() {
        return type;
    }

    public String getSubtype() {
        return subtype;
    }

    public static MimeType valueOf(String value) {
        int i = value.indexOf('/');
        return i < 0 ? new MimeType(value, null) : new MimeType(value.substring(0, i), value.substring(i + 1));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof MimeType && toString().equals(o.toString());
    }

    @Override
    public int hashCode() {
        return toString().hashCode();
    }

    @Override
    public String toString() {
        return subtype != null ? type + "/" + subtype : type;
    }
}
