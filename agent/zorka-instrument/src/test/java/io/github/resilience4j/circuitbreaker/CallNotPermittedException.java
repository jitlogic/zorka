package io.github.resilience4j.circuitbreaker;

public class CallNotPermittedException extends RuntimeException {

    public CallNotPermittedException(CircuitBreaker breaker) {
        super("CircuitBreaker '" + breaker.getName() + "' is " + breaker.getState()
            + " and does not permit further calls");
    }
}
