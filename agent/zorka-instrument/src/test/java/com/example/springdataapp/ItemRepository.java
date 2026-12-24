package com.example.springdataapp;

import io.reactivex.rxjava3.core.Flowable;
import kotlinx.coroutines.flow.Flow;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** A repository of the application; what its methods do is given to {@link SpringDataScenarios#call}. */
public interface ItemRepository {

    Object findById(Object id);

    List<Object> findByName(String name);

    Stream<Object> streamAll();

    Optional<Object> findOne(Object id);

    Mono<Object> findLater(String name);

    Flux<Object> findAllLater();

    ItemPublisher findPublished();

    Flowable<Object> findFlowable();

    Flow<Object> findFlow();

    /** Stands for a Kotlin {@code suspend} function. */
    Object findSuspended(String name);
}
