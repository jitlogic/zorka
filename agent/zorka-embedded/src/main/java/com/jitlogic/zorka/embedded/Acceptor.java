/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.embedded;

import com.jitlogic.zorka.core.bridge.ServiceFailures;

/**
 * Takes one kind of service of the application, see {@link ServiceRegistry#accept}. {@link #activate} and
 * {@link #deactivate} run under the lock of the service's name: they only set fields and never call the application.
 *
 * @param <T> the consumer that is made from a service
 */
interface Acceptor<T> {

    /**
     * Makes the consumer. Runs outside the lock.
     *
     * @param failures those of this registration, for the calls of the consumer; closed before {@link #deactivate}
     * @return never null; that or an exception refuses the registration
     */
    T unpack(Object service, ServiceFailures failures);

    /** It is the oldest registration now. */
    void activate(T consumer);

    /** It was active and is removed. Always before the next {@link #activate}. */
    void deactivate(T consumer);
}
