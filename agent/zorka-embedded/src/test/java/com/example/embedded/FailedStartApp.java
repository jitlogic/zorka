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

import com.example.embedded.bridge.AppSide;
import com.jitlogic.zorka.embedded.fork.TestLauncher;

import java.util.Map;

/**
 * Starts the Agent so that it fails: with the argument {@code no-resources} at the beginning, otherwise after it has
 * registered its transformer.
 */
public final class FailedStartApp {

    private FailedStartApp() {
    }

    public static void main(String[] args) throws Exception {
        Map<String, Object> request = TestLauncher.request();
        if (args.length > 0 && args[0].equals("no-resources")) {
            request.put("resources", null);
        } else {
            TestLauncher.afterAddTransformer(() -> {
                throw new IllegalStateException("refused\nby the test");
            });
        }

        App.say("reason", TestLauncher.start(request));

        App.sayTransformers();
        App.say("agent", AgentView.embedded() != null);
        AppSide side = new AppSide(null);
        App.say("service", side.apply("find", "metrics"));
        ((Runnable) side.apply("provide", "spans")).run();
        App.say("constructing threads", App.threads("ZORKA-threads"));
        Counted.call();
        TestLauncher.afterAddTransformer(null);
        App.sayRefusedStart(() -> TestLauncher.start(TestLauncher.request()));
        App.say("transformers added later", TestLauncher.added());
    }
}
