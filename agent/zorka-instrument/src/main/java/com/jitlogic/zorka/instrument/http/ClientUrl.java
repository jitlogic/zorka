/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.http;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.function.BiConsumer;

/** A client URL ({@code String}, {@code URI}, {@code URL}), parsed once for the request state and the Span. */
final class ClientUrl {

    private static final ClientUrl NONE = new ClientUrl(null, null, null);

    /** {@link HttpModule#fullUrl}; null for no URL. */
    private final String full;
    /** Null when the URL is malformed or has no host. */
    private final String host;
    private final Integer port;

    private ClientUrl(String full, String host, Integer port) {
        this.full = full;
        this.host = host;
        this.port = port;
    }

    static ClientUrl of(Object url) {
        String full = HttpModule.fullUrl(url);
        if (full == null) {
            return NONE;
        }
        try {
            URI u = new URI(full);
            Integer port = u.getPort() >= 0 ? Integer.valueOf(u.getPort()) : HttpModule.defaultPort(u.getScheme());
            return new ClientUrl(full, u.getHost(), port);
        } catch (URISyntaxException e) {
            return new ClientUrl(full, null, null);
        }
    }

    /** @return the host, or null */
    String host() {
        return host;
    }

    /**
     * Gives {@code url.full}, {@code server.address} and {@code server.port} (the default of the scheme when the URL
     * has none) to {@code sink}.
     */
    void attrs(BiConsumer<String, Object> sink) {
        if (full == null) {
            return;
        }
        sink.accept("url.full", full);
        if (host != null) {
            sink.accept("server.address", host);
            if (port != null) {
                sink.accept("server.port", port);
            }
        }
    }
}
