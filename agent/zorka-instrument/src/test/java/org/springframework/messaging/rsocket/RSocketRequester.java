package org.springframework.messaging.rsocket;

import io.rsocket.Payload;
import io.rsocket.RSocket;
import io.rsocket.util.ByteBufPayload;
import org.springframework.util.MimeType;
import reactor.core.CoreSubscriber;

import java.util.concurrent.Executor;

/**
 * Fake of Spring's {@code RSocketRequester} and its request spec: the metadata is encoded at subscription on the
 * caller's thread, then the rsocket-core publisher is made and subscribed on {@code subscribeOn} (the caller's
 * thread when connected, the connecting thread otherwise, as rsocket-core's {@code RSocketClient}).
 */
public final class RSocketRequester {

    private final RSocket rsocket;
    private final MimeType metadataMimeType;

    public RSocketRequester(RSocket rsocket, MimeType metadataMimeType) {
        this.rsocket = rsocket;
        this.metadataMimeType = metadataMimeType;
    }

    public RequestSpec route(String route) {
        return new RequestSpec(route);
    }

    public final class RequestSpec {
        private final MetadataEncoder metadataEncoder = new MetadataEncoder(metadataMimeType);
        private String data = "";

        RequestSpec(String route) {
            if (route != null) {
                metadataEncoder.route(route);
            }
        }

        public RequestSpec metadata(Object metadata, MimeType mimeType) {
            metadataEncoder.metadata(metadata, mimeType);
            return this;
        }

        /** As a metadata value that is a {@code Mono}: the entries are encoded from a resolved copy. */
        public RequestSpec asyncMetadata() {
            metadataEncoder.asyncValues();
            return this;
        }

        public RequestSpec data(String data) {
            this.data = data;
            return this;
        }

        private Payload payload() {
            return ByteBufPayload.create(data, metadataEncoder.encode());
        }

        public void retrieveMono(final CoreSubscriber<? super Payload> s, Executor subscribeOn) {
            final Payload p = payload();
            subscribeOn.execute(() -> rsocket.requestResponse(p).subscribe(s));
        }

        /** As a requester built with {@code tcp()}/{@code transport()}: sent through rsocket-core's client. */
        public void retrieveMono(CoreSubscriber<? super Payload> s, io.rsocket.core.DefaultRSocketClient client) {
            client.requestResponse(payload(), s);
        }

        public void retrieveFlux(final CoreSubscriber<? super Payload> s, Executor subscribeOn) {
            final Payload p = payload();
            subscribeOn.execute(() -> rsocket.requestStream(p).subscribe(s));
        }

        public void send(final CoreSubscriber<? super Void> s, Executor subscribeOn) {
            final Payload p = payload();
            subscribeOn.execute(() -> rsocket.fireAndForget(p).subscribe(s));
        }
    }
}
