package org.springframework.data.jdbc.core;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.relational.core.query.Query;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Fake: every operation runs {@code work}, except {@link #saveAll}, which saves one by one as the real one may. */
public class JdbcAggregateTemplate implements JdbcAggregateOperations {

    private final Runnable work;

    public JdbcAggregateTemplate(Runnable work) {
        this.work = work;
    }

    @Override
    public <T> T save(T instance) {
        work.run();
        return instance;
    }

    @Override
    public <T> List<T> saveAll(Iterable<T> instances) {
        List<T> ret = new ArrayList<T>();
        if (instances instanceof List) {
            for (T instance : instances) {
                ret.add(save(instance));
            }
        }
        return ret;
    }

    @Override
    public <T> T insert(T instance) {
        work.run();
        return instance;
    }

    @Override
    public <T> List<T> insertAll(Iterable<T> instances) {
        work.run();
        return null;
    }

    @Override
    public <T> T update(T instance) {
        work.run();
        return instance;
    }

    @Override
    public <T> List<T> updateAll(Iterable<T> instances) {
        work.run();
        return null;
    }

    @Override
    public <T> T upsert(T instance) {
        work.run();
        return instance;
    }

    @Override
    public long count(Class<?> domainType) {
        work.run();
        return 0;
    }

    @Override
    public <T> long count(Query query, Class<T> domainType) {
        work.run();
        return 0;
    }

    @Override
    public <T> boolean exists(Query query, Class<T> domainType) {
        work.run();
        return false;
    }

    @Override
    public <T> boolean existsById(Object id, Class<T> domainType) {
        work.run();
        return false;
    }

    @Override
    public <T> T findById(Object id, Class<T> domainType) {
        work.run();
        return null;
    }

    @Override
    public <T> List<T> findAllById(Iterable<?> ids, Class<T> domainType) {
        work.run();
        return null;
    }

    @Override
    public <T> List<T> findAll(Class<T> domainType) {
        work.run();
        return null;
    }

    @Override
    public <T> List<T> findAll(Class<T> domainType, Sort sort) {
        work.run();
        return null;
    }

    @Override
    public <T> Object findAll(Class<T> domainType, Pageable pageable) {
        work.run();
        return null;
    }

    @Override
    public <T> Object findOne(Query query, Class<T> domainType) {
        work.run();
        return null;
    }

    @Override
    public <T> List<T> findAll(Query query, Class<T> domainType) {
        work.run();
        return null;
    }

    @Override
    public <T> Object findAll(Query query, Class<T> domainType, Pageable pageable) {
        work.run();
        return null;
    }

    @Override
    public <T> Stream<T> streamAll(Class<T> domainType) {
        work.run();
        return null;
    }

    @Override
    public <T> Stream<T> streamAll(Class<T> domainType, Sort sort) {
        work.run();
        return null;
    }

    @Override
    public <T> Stream<T> streamAll(Query query, Class<T> domainType) {
        work.run();
        return null;
    }

    @Override
    public <T> Stream<T> streamAllByIds(Iterable<?> ids, Class<T> domainType) {
        work.run();
        return null;
    }

    @Override
    public <T> void deleteById(Object id, Class<T> domainType) {
        work.run();
    }

    @Override
    public <T> void deleteAllById(Iterable<?> ids, Class<T> domainType) {
        work.run();
    }

    @Override
    public <T> void delete(T aggregateRoot) {
        work.run();
    }

    @Override
    public void deleteAll(Class<?> domainType) {
        work.run();
    }

    @Override
    public <T> void deleteAll(Iterable<? extends T> aggregateRoots) {
        work.run();
    }

    @Override
    public <T> void deleteAllByQuery(Query query, Class<T> domainType) {
        work.run();
    }

    @Override
    public Object getConverter() {
        return null;
    }

    @Override
    public Object getDataAccessStrategy() {
        return null;
    }

    @Override
    public <T> Object getRowMapper(Class<T> domainType) {
        return null;
    }
}
