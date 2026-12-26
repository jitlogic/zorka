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

package com.jitlogic.zorka.core.spy.output;

/** Sends the blocks of an output to zico. Called by one thread at a time, in order. */
public interface TraceTransport {

    /** Kinds of block: {@code AGD} holds symbols and methods, {@code TRC} holds a trace. */
    int AGD = 0, TRC = 1;

    /**
     * Sends one block.
     * <p/>
     * Never throws an Exception: it logs its own failures. An Error goes up. (An output takes an Exception for a failure
     * of the encoding, before anything was sent: it would mark as lost a Span that zico may have stored.)
     *
     * @param kind {@link #AGD} or {@link #TRC}
     * @param sessionId the session of the output, which the symbols and methods belong to
     * @param traceId1 first half of the trace id; with {@code traceId2} also 0, there is none
     * @param traceId2 second half of the trace id, 0 for an id of 64 bits
     * @param reset true for the first block of a new session
     * @param body holds the block in its first {@code length} bytes. {@link LTraceOutput} gives a fresh array of exactly
     *             {@code length} bytes with each call, which the transport may keep; {@link STraceHttpOutput} gives a
     *             longer buffer that it uses again after the call
     * @param length length of the block
     * @param sessionMayExpire whether an answer that the session is unknown may still be taken for an expired session:
     *                         only the first such answer of a record, and only when the record can be sent again
     */
    Answer send(int kind, String sessionId, long traceId1, long traceId2, boolean reset,
                byte[] body, int length, boolean sessionMayExpire);

    /**
     * Whether this transport cannot always take data. Constant for its life. When true, the records wait in the queue of
     * the output while {@link #canTake} is false; when false, the output never asks it.
     */
    default boolean mayWait() {
        return false;
    }

    /**
     * Whether it can take data now. Called by any thread, also by the application's: cheap, never throws, takes no lock,
     * does not wait and logs nothing (the output's thread asks right before it parks and could lose a wake-up). The
     * answer may change before the following {@link #send}, which then has to say so.
     */
    default boolean canTake() {
        return true;
    }

    /**
     * Called once by each output, while it is created.
     *
     * @param wake to be run whenever the answer of {@link #canTake} may have changed, after the change is visible to other
     *             threads; by any thread, and also before the output is started
     */
    default void onChange(Runnable wake) {
    }

    enum Result {
        STORED,
        /** A new session has to be started and the record sent again. */
        SESSION_UNKNOWN,
        FAILED
    }

    /** What became of a block. */
    final class Answer {

        private final Result result;
        private final boolean surelyNotStored, sessionExpired;

        public Answer(Result result, boolean surelyNotStored) {
            this(result, surelyNotStored, false);
        }

        Answer(Result result, boolean surelyNotStored, boolean sessionExpired) {
            this.result = result;
            this.surelyNotStored = surelyNotStored;
            this.sessionExpired = sessionExpired;
        }

        public Result result() {
            return result;
        }

        /** True when zico has surely stored nothing of the block. */
        public boolean surelyNotStored() {
            return surelyNotStored;
        }

        /** True when the transport has taken the answer for the expired session that {@code sessionMayExpire} allows. */
        public boolean sessionExpired() {
            return sessionExpired;
        }
    }
}
