package com.example.http.mvc;

/** Stands for Spring's {@code HandlerExecutionChain}: {@code getHandler()}. Not instrumented. */
public class MvcChain {

    private final Object handler;

    public MvcChain(Object handler) {
        this.handler = handler;
    }

    public Object getHandler() {
        return handler;
    }
}
