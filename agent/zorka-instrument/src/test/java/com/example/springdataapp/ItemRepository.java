package com.example.springdataapp;

import reactor.core.publisher.Mono;

import java.util.List;
import java.util.stream.Stream;

/** A repository of the application; what its methods do is given to {@link SpringDataScenarios#call}. */
public interface ItemRepository {

    Object findById(Object id);

    List<Object> findByName(String name);

    Stream<Object> streamAll();

    Mono<Object> findLater(String name);

    /** Stands for a Kotlin {@code suspend} function. */
    Object findSuspended(String name);
}
