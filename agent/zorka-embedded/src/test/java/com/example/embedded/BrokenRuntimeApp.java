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
package com.example.embedded;

import com.jitlogic.zorka.embedded.fork.TestLauncher;

import java.util.Map;

/**
 * Starts the Agent without {@code resources}, from a Runtime in which a class is missing. Touches no class of the
 * Runtime but the entry.
 */
public final class BrokenRuntimeApp {

    private BrokenRuntimeApp() {
    }

    public static void main(String[] args) throws Exception {
        Map<String, Object> request = TestLauncher.request();
        request.put("resources", null);

        App.say("reason", TestLauncher.start(request));

        App.sayTransformers();
        App.say("constructing threads", App.threads("ZORKA-threads"));
        App.sayRefusedStart(() -> TestLauncher.start(TestLauncher.request()));
    }
}
