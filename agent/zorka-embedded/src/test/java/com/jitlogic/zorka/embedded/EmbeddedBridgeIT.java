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

import com.example.embedded.BridgeApp;
import com.example.embedded.SpansApp;
import org.junit.Test;

import static org.junit.Assert.*;

/** The Bridge of the packaged Runtime, found by its name in the bootstrap loader. */
public class EmbeddedBridgeIT {

    @Test
    public void anApplicationSubscribesAndIsForgottenAfterTheEnd() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("bridge", BridgeApp.class).run();

        run.assertValue("reason", "null");
        run.assertValue("unknown service", "null");
        run.assertValue("calls before subscribe returned", "1");
        run.assertValue("loader collected", "true");
        assertEquals("only the start line\n" + run.diag, 1, run.zorkaLines().size());
    }

    @Test
    public void anApplicationOffersSpansAndIsForgottenAfterTheRemoval() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("bridge-spans", SpansApp.class).run();

        run.assertValue("reason", "null");
        run.assertValue("registered", "true");
        run.assertValue("span groups", "[]");
        run.assertValue("registered after the removal", "false");
        run.assertValue("loader collected", "true");
        assertEquals("only the start line\n" + run.diag, 1, run.zorkaLines().size());
    }
}
