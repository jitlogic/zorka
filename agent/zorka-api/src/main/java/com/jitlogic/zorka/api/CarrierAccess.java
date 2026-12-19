/*
 * Copyright (c) 2012-2020 Rafał Lewczuk All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jitlogic.zorka.api;

/**
 * Reads and writes the headers (or properties) of one kind of application object that carries trace context: an
 * outbound HTTP request, a message, a map of message headers. A Module implements it with {@link Dyn} glue and hands
 * it to {@link Tracer#injectContext} or {@link Tracer#linkFrom}.
 * <p>
 * Names are the lower-case names of {@link Tracer#CTX_HEADERS} and {@link Tracer#DH_UBER_CTX} followed by a baggage
 * key. An implementation applies the carrier's own case rules (HTTP headers are case-insensitive, JMS properties
 * are not) and must not write to a carrier in a way that replaces a value the application set.
 * <p>
 * Either method may throw, for example on a read-only or already sent carrier; the agent catches it and skips the
 * carrier.
 *
 * @since 1.1
 */
public interface CarrierAccess {

    /**
     * Returns the value of header {@code name} of the carrier.
     *
     * @param carrier the application object
     * @param name    lower-case header name
     * @return the value, or {@code null} when the carrier has no such header
     */
    String get(Object carrier, String name);

    /**
     * Writes header {@code name} of the carrier.
     *
     * @param carrier the application object
     * @param name    lower-case header name
     * @param value   the value to write
     */
    void set(Object carrier, String name, String value);
}
