package org.springframework.web.reactive.socket;

/** Test stub under Spring's name: a reactive handler (here returning nothing). */
public interface WebSocketHandler {

    Object handle(WebSocketSession session);
}
