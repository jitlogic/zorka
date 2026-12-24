package org.springframework.data.repository.query;

/** Fake of the query object behind a query method. */
public interface RepositoryQuery {

    Object execute(Object[] parameters);
}
