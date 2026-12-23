package org.springframework.ai.model;

/** Test fixture under Spring AI's name: its generic {@code call} gives every model a bridge method. */
public interface Model<Q, R> {
    R call(Q request);
}
