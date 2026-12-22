package org.springframework.http;

/** Test stub under Spring's name: an outgoing message (server response or client request) and its headers. */
public interface ReactiveHttpOutputMessage {

    HttpHeaders getHeaders();
}
