package org.springframework.jdbc.core.simple;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.function.Supplier;

/** Fake: the specs run their statements through the templates, as Spring's do. */
public class DefaultJdbcClient implements JdbcClient {

    private final JdbcTemplate template = new JdbcTemplate();
    private final NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate();

    @Override
    public StatementSpec sql(Supplier<Object> work) {
        return new DefaultStatementSpec(work);
    }

    private class DefaultStatementSpec implements StatementSpec {

        private final Supplier<Object> work;

        DefaultStatementSpec(Supplier<Object> work) {
            this.work = work;
        }

        @Override
        public ResultQuerySpec query() {
            return new IndexedParamResultQuerySpec(work);
        }

        @Override
        public MappedQuerySpec query(Class<?> type) {
            return new IndexedParamMappedQuerySpec(work);
        }

        @Override
        public Object query(StringBuilder extractor) {
            return template.query(work);
        }

        @Override
        public Object update() {
            return template.update(work);
        }

        @Override
        public BatchSpec batch() {
            return new DefaultBatchSpec();
        }

        private class DefaultBatchSpec implements BatchSpec {

            @Override
            public Object update() {
                return named.batchUpdate(work);
            }
        }
    }

    private class IndexedParamResultQuerySpec implements ResultQuerySpec {

        private final Supplier<Object> work;

        IndexedParamResultQuerySpec(Supplier<Object> work) {
            this.work = work;
        }

        @Override
        public Object listOfRows() {
            return template.queryForList(work);
        }

        @Override
        public Object rowSet() {
            return template.queryForRowSet(work);
        }

        @Override
        public Object singleColumn() {
            return template.queryForList(work);
        }

        @Override
        public Object singleRow() {
            return template.queryForMap(work);
        }
    }

    private class IndexedParamMappedQuerySpec implements MappedQuerySpec {

        private final Supplier<Object> work;

        IndexedParamMappedQuerySpec(Supplier<Object> work) {
            this.work = work;
        }

        @Override
        public Object list() {
            return named.query(work);
        }

        @Override
        public Object stream() {
            return template.queryForStream(work);
        }
    }
}
