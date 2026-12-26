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

import org.slf4j.impl.ConsoleTrapper;
import org.slf4j.impl.ZorkaLogLevel;

/**
 * Prints the messages for the user of the application (Agent design § 5, "Messages"). Not through a logger:
 * {@code zorka.log} does not affect them.
 */
final class Messages {

    private static final ConsoleTrapper CONSOLE = new ConsoleTrapper();

    private Messages() {
    }

    /** @param e printed with its stack trace; may be null */
    static void print(ZorkaLogLevel level, String text, Throwable e) {
        CONSOLE.trap(level, "zorka", text, e);
    }
}
