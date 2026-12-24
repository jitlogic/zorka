package org.springframework.data.neo4j.core;

/** Test stub: the abstract methods of the real interface, by name. */
public interface Neo4jOperations {

    void count();

    void deleteAll();

    void deleteAllById();

    void deleteById();

    void deleteByIdWithVersion();

    void existsById();

    void findAll();

    void findAllById();

    void findById();

    void findOne();

    void save();

    void saveAll();

    void toExecutableQuery();
}
