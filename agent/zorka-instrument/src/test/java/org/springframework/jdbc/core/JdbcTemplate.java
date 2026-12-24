package org.springframework.jdbc.core;

import java.util.function.Supplier;

public class JdbcTemplate implements JdbcOperations {

    @Override
    public Object batchUpdate(Supplier<Object> work) {
        return work.get();
    }

    @Override
    public Object call(Supplier<Object> work) {
        return work.get();
    }

    @Override
    public Object execute(Supplier<Object> work) {
        return work.get();
    }

    @Override
    public Object query(Supplier<Object> work) {
        return work.get();
    }

    @Override
    public Object queryForList(Supplier<Object> work) {
        return work.get();
    }

    @Override
    public Object queryForMap(Supplier<Object> work) {
        return work.get();
    }

    @Override
    public Object queryForObject(Supplier<Object> work) {
        return work.get();
    }

    @Override
    public Object queryForRowSet(Supplier<Object> work) {
        return work.get();
    }

    @Override
    public Object queryForStream(Supplier<Object> work) {
        return work.get();
    }

    @Override
    public Object update(Supplier<Object> work) {
        return work.get();
    }
}
