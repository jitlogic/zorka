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

package com.jitlogic.zorka.common.cbor;

/**
 * The collector does not know the session: the request must be sent again, after a new session is started. zico answers
 * HTTP 401 then; it never sends 412, which is handled alike.
 */
public class CborResendException extends RuntimeException {

    private final boolean refused;

    /**
     * @param msg the message
     * @param refused true when zico has surely not stored what the request held: the request was sent once and the reply
     *                says nothing was stored
     */
    public CborResendException(String msg, boolean refused) {
        super(msg);
        this.refused = refused;
    }

    /** @return true when zico has surely not stored what the request held */
    public boolean isRefused() {
        return refused;
    }
}
