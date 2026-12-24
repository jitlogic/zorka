package org.bson;

/** Test stub named as the bson string. */
public class BsonString extends BsonValue {

    private final String value;

    public BsonString(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}
