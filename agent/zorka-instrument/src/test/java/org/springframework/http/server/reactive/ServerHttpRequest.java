package org.springframework.http.server.reactive;

import org.springframework.http.ReactiveHttpInputMessage;

/** Test stub under Spring's name: a reactive server request. */
public interface ServerHttpRequest extends ReactiveHttpInputMessage {

    String getPath();
}
