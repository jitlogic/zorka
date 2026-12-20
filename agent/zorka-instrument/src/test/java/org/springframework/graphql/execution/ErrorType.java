package org.springframework.graphql.execution;

import graphql.ErrorClassification;

/** Fake of Spring GraphQL's classifications. */
public enum ErrorType implements ErrorClassification {
    BAD_REQUEST, UNAUTHORIZED, FORBIDDEN, NOT_FOUND, INTERNAL_ERROR
}
