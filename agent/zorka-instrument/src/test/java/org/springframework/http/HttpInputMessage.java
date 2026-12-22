package org.springframework.http;

/** Fake of Spring's {@code HttpInputMessage}: headers only (bodies are never read by the agent). */
public interface HttpInputMessage {

    HttpHeaders getHeaders();
}
