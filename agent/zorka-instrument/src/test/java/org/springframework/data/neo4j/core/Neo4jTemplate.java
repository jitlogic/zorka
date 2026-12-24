package org.springframework.data.neo4j.core;

/** Test stub: every method runs one query, as {@code query} does it. */
public final class Neo4jTemplate implements Neo4jOperations {

    private final Runnable query;

    public Neo4jTemplate(Runnable query) {
        this.query = query;
    }

    @Override
    public void count() {
        query.run();
    }

    @Override
    public void deleteAll() {
        query.run();
    }

    @Override
    public void deleteAllById() {
        query.run();
    }

    @Override
    public void deleteById() {
        query.run();
    }

    @Override
    public void deleteByIdWithVersion() {
        query.run();
    }

    @Override
    public void existsById() {
        query.run();
    }

    @Override
    public void findAll() {
        query.run();
    }

    @Override
    public void findAllById() {
        query.run();
    }

    @Override
    public void findById() {
        query.run();
    }

    @Override
    public void findOne() {
        query.run();
    }

    /** As the real template: reads before it writes, through its own public method. */
    @Override
    public void save() {
        findById();
        query.run();
    }

    @Override
    public void saveAll() {
        query.run();
    }

    @Override
    public void toExecutableQuery() {
        query.run();
    }

    /** Not a method of the interface. */
    public void setBeanClassLoader() {
        query.run();
    }
}
