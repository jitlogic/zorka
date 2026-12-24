package org.apache.ibatis.mapping;

/** A fake of MyBatis's mapped statement; its {@code getId} may fail. */
public final class MappedStatement {

    private final String id;
    private final RuntimeException failure;

    public MappedStatement(String id, RuntimeException failure) {
        this.id = id;
        this.failure = failure;
    }

    public String getId() {
        if (failure != null) {
            throw failure;
        }
        return id;
    }
}
