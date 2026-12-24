package org.springframework.jdbc.core.namedparam;

import java.util.function.Supplier;

/** Fake: as {@code JdbcOperations}, without {@code call}. */
public interface NamedParameterJdbcOperations {

    Object batchUpdate(Supplier<Object> work);

    Object execute(Supplier<Object> work);

    Object query(Supplier<Object> work);

    Object queryForList(Supplier<Object> work);

    Object queryForMap(Supplier<Object> work);

    Object queryForObject(Supplier<Object> work);

    Object queryForRowSet(Supplier<Object> work);

    Object queryForStream(Supplier<Object> work);

    Object update(Supplier<Object> work);
}
