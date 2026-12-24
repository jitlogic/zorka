package org.springframework.jdbc.core;

import java.util.function.Supplier;

/** Fake: the operation names of Spring's interface; every operation runs the work it is given. */
public interface JdbcOperations {

    Object batchUpdate(Supplier<Object> work);

    Object call(Supplier<Object> work);

    Object execute(Supplier<Object> work);

    Object query(Supplier<Object> work);

    Object queryForList(Supplier<Object> work);

    Object queryForMap(Supplier<Object> work);

    Object queryForObject(Supplier<Object> work);

    Object queryForRowSet(Supplier<Object> work);

    Object queryForStream(Supplier<Object> work);

    Object update(Supplier<Object> work);
}
