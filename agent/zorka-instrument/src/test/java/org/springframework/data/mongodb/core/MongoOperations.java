package org.springframework.data.mongodb.core;

import java.util.List;

/** Test stub named as Spring Data MongoDB's operations. */
public interface MongoOperations {

    <T> T insert(T entity);

    <T> List<T> find(Object query, Class<T> entityClass);

    <T> T findOne(Object query, Class<T> entityClass);

    Object getConverter();
}
