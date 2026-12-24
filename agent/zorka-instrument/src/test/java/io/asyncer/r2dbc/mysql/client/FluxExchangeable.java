package io.asyncer.r2dbc.mysql.client;

import io.asyncer.r2dbc.mysql.message.server.ServerMessage;
import reactor.core.publisher.SynchronousSink;

import java.util.function.BiConsumer;

/** Fake of a request that is its own response handler. */
public abstract class FluxExchangeable<T> implements BiConsumer<ServerMessage, SynchronousSink<T>>, Disposable {
}
