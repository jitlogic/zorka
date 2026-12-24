package org.springframework.jdbc.core.simple;

import java.util.function.Supplier;

/** Fake of the client of spring-jdbc 7.1: the statement's work is given where Spring takes the SQL text. */
public interface JdbcClient {

    StatementSpec sql(Supplier<Object> work);

    interface StatementSpec {

        /** Builds a spec; no JDBC yet. */
        ResultQuerySpec query();

        /** Builds a spec; no JDBC yet. */
        MappedQuerySpec query(Class<?> type);

        /** As with a {@code ResultSetExtractor}: runs the statement. */
        Object query(StringBuilder extractor);

        Object update();

        BatchSpec batch();
    }

    interface ResultQuerySpec {

        Object listOfRows();

        Object rowSet();

        Object singleColumn();

        Object singleRow();

        default Object singleValue() {
            return singleColumn();
        }

        default Object optionalValue() {
            return singleColumn();
        }
    }

    interface MappedQuerySpec {

        Object list();

        Object stream();

        default Object single() {
            return list();
        }

        default Object optional() {
            return list();
        }

        default Object set() {
            return list();
        }
    }

    interface BatchSpec {

        Object update();
    }
}
