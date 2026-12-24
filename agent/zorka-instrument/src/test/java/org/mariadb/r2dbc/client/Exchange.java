package org.mariadb.r2dbc.client;

import org.mariadb.r2dbc.message.ServerMessage;
import reactor.core.publisher.FluxSink;

/** Fake of one request and its response. */
public class Exchange {
    private final FluxSink<ServerMessage> sink;
    private final DecoderState initialState;
    private final String sql;

    public Exchange(FluxSink<ServerMessage> sink, DecoderState initialState, String sql) {
        this.sink = sink;
        this.initialState = initialState;
        this.sql = sql;
    }

    public boolean isCancelled() {
        return sink.isCancelled();
    }

    public void onError(Throwable throwable) {
        if (!sink.isCancelled()) {
            sink.error(throwable);
        }
    }

    public boolean emit(ServerMessage message) {
        if (sink.isCancelled()) {
            return message.ending();
        }
        sink.next(message);
        if (message.ending()) {
            if (!sink.isCancelled()) {
                sink.complete();
            }
            return true;
        }
        return false;
    }
}
