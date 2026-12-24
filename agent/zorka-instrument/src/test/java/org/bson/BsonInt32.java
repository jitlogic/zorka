package org.bson;

/** Test stub named as the bson integer. */
public class BsonInt32 extends BsonValue {

    private final int value;

    public BsonInt32(int value) {
        this.value = value;
    }

    public int getValue() {
        return value;
    }
}
