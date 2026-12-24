package org.springframework.jdbc.core.namedparam;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.function.Supplier;

/** Fake: every operation delegates to a {@code JdbcTemplate}. */
public class NamedParameterJdbcTemplate implements NamedParameterJdbcOperations {

    private final JdbcTemplate template = new JdbcTemplate();

    @Override
    public Object batchUpdate(Supplier<Object> work) {
        return template.batchUpdate(work);
    }

    @Override
    public Object execute(Supplier<Object> work) {
        return template.execute(work);
    }

    @Override
    public Object query(Supplier<Object> work) {
        return template.query(work);
    }

    @Override
    public Object queryForList(Supplier<Object> work) {
        return template.queryForList(work);
    }

    @Override
    public Object queryForMap(Supplier<Object> work) {
        return template.queryForMap(work);
    }

    @Override
    public Object queryForObject(Supplier<Object> work) {
        return template.queryForObject(work);
    }

    @Override
    public Object queryForRowSet(Supplier<Object> work) {
        return template.queryForRowSet(work);
    }

    @Override
    public Object queryForStream(Supplier<Object> work) {
        return template.queryForStream(work);
    }

    @Override
    public Object update(Supplier<Object> work) {
        return template.update(work);
    }
}
