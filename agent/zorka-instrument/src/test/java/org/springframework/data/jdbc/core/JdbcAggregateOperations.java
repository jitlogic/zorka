package org.springframework.data.jdbc.core;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.relational.core.query.Query;

import java.util.List;
import java.util.stream.Stream;

/** Fake with the operations of Spring Data JDBC 3.0 to 4.2, and the getters of 4.x. */
public interface JdbcAggregateOperations {

    <T> T save(T instance);

    <T> List<T> saveAll(Iterable<T> instances);

    <T> T insert(T instance);

    <T> List<T> insertAll(Iterable<T> instances);

    <T> T update(T instance);

    <T> List<T> updateAll(Iterable<T> instances);

    <T> T upsert(T instance);

    long count(Class<?> domainType);

    <T> long count(Query query, Class<T> domainType);

    <T> boolean exists(Query query, Class<T> domainType);

    <T> boolean existsById(Object id, Class<T> domainType);

    <T> T findById(Object id, Class<T> domainType);

    <T> List<T> findAllById(Iterable<?> ids, Class<T> domainType);

    <T> List<T> findAll(Class<T> domainType);

    <T> List<T> findAll(Class<T> domainType, Sort sort);

    <T> Object findAll(Class<T> domainType, Pageable pageable);

    <T> Object findOne(Query query, Class<T> domainType);

    <T> List<T> findAll(Query query, Class<T> domainType);

    <T> Object findAll(Query query, Class<T> domainType, Pageable pageable);

    <T> Stream<T> streamAll(Class<T> domainType);

    <T> Stream<T> streamAll(Class<T> domainType, Sort sort);

    <T> Stream<T> streamAll(Query query, Class<T> domainType);

    <T> Stream<T> streamAllByIds(Iterable<?> ids, Class<T> domainType);

    <T> void deleteById(Object id, Class<T> domainType);

    <T> void deleteAllById(Iterable<?> ids, Class<T> domainType);

    <T> void delete(T aggregateRoot);

    void deleteAll(Class<?> domainType);

    <T> void deleteAll(Iterable<? extends T> aggregateRoots);

    <T> void deleteAllByQuery(Query query, Class<T> domainType);

    Object getConverter();

    Object getDataAccessStrategy();

    <T> Object getRowMapper(Class<T> domainType);
}
