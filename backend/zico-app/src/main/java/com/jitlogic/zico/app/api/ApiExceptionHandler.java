package com.jitlogic.zico.app.api;

import com.jitlogic.zico.app.web.InvalidQueryParamException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Errors of the JSON API as {@code application/problem+json}; other controllers are not affected. */
@RestControllerAdvice(basePackages = "com.jitlogic.zico.app.api")
class ApiExceptionHandler {

    @ExceptionHandler(InvalidQueryParamException.class)
    ProblemDetail invalidParam(InvalidQueryParamException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail notFound(NotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(RotateUnsupportedException.class)
    ProblemDetail rotateUnsupported(RotateUnsupportedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }
}
