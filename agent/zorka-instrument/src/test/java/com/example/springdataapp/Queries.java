package com.example.springdataapp;

import org.springframework.data.repository.query.RepositoryQuery;

import java.util.concurrent.Callable;

/** Query objects with the class names of the Spring Data stores; {@code execute} is in their base class, as in JPA's. */
final class Queries {

    private Queries() {
    }

    abstract static class AbstractQuery implements RepositoryQuery {

        Callable<?> body;

        @Override
        public Object execute(Object[] parameters) {
            try {
                return body.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    static class PartTreeJpaQuery extends AbstractQuery {
    }

    static class SimpleJpaQuery extends AbstractQuery {
    }

    static class NativeJpaQuery extends AbstractQuery {
    }

    static class NamedQuery extends AbstractQuery {
    }

    static class StoredProcedureJpaQuery extends AbstractQuery {
    }

    static class StringBasedJdbcQuery extends AbstractQuery {
    }

    static class ElasticsearchStringQuery extends AbstractQuery {
    }

    static RepositoryQuery of(String name, Callable<?> body) {
        for (AbstractQuery q : new AbstractQuery[]{new PartTreeJpaQuery(), new SimpleJpaQuery(), new NativeJpaQuery(),
            new NamedQuery(), new StoredProcedureJpaQuery(), new StringBasedJdbcQuery(),
            new ElasticsearchStringQuery()}) {
            if (q.getClass().getSimpleName().equals(name)) {
                q.body = body;
                return q;
            }
        }
        throw new IllegalArgumentException(name);
    }
}
