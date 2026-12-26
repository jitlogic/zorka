package com.jitlogic.zico.app.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * The 409 of {@code rotate} as {@code application/problem+json}; the errors of the reading requests are answers of the
 * console.
 */
@RestControllerAdvice(basePackages = "com.jitlogic.zico.app.api")
class ApiExceptionHandler {

    @ExceptionHandler(RotateUnsupportedException.class)
    ProblemDetail rotateUnsupported(RotateUnsupportedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }
}
