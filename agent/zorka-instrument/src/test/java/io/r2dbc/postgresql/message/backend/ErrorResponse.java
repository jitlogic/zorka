package io.r2dbc.postgresql.message.backend;

import java.util.Arrays;
import java.util.List;

/** Fake of an error of the server. */
public class ErrorResponse implements BackendMessage {
    private final String code;
    private final boolean reprepare;

    /** @param reprepare true for an error the driver answers by preparing the statement again */
    public ErrorResponse(String code, boolean reprepare) {
        this.code = code;
        this.reprepare = reprepare;
    }

    public List<Field> getFields() {
        return Arrays.asList(new Field(Field.FieldType.SEVERITY, "ERROR"), new Field(Field.FieldType.CODE, code),
            new Field(Field.FieldType.MESSAGE, "failed"));
    }

    public boolean isReprepare() {
        return reprepare;
    }
}
