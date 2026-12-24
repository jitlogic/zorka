package io.r2dbc.postgresql.message.backend;

/** Fake of a field of an error. */
public final class Field {

    public enum FieldType { SEVERITY, CODE, MESSAGE }

    private final FieldType type;
    private final String value;

    public Field(FieldType type, String value) {
        this.type = type;
        this.value = value;
    }

    public FieldType getType() {
        return type;
    }

    public String getValue() {
        return value;
    }
}
