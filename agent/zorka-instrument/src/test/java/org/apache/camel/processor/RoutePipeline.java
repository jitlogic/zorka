package org.apache.camel.processor;

import org.apache.camel.AsyncProcessor;

import java.util.List;

/** Fake of the pipeline of a route; like Camel's, it declares no {@code process}. */
public class RoutePipeline extends Pipeline {

    /** A route with this id throws when it is asked for it. */
    public static final String HOSTILE_ID = "hostile";

    public RoutePipeline(List<AsyncProcessor> steps) {
        super(steps);
    }
}
