package com.example.websocket;

/** The app's STOMP controller: {@code greet} answers, {@code boom} throws. */
public class GreetingController {

    public String greet(Object payload) {
        return "hello " + payload;
    }

    public String boom(Object payload) {
        throw new IllegalStateException("boom");
    }
}
