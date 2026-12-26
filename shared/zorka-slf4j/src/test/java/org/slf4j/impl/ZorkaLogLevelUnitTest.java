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
package org.slf4j.impl;

import org.junit.Test;

import java.util.Arrays;
import java.util.Locale;
import java.util.Properties;

import static org.junit.Assert.*;

/** Which texts name a level of a logger, as {@link ZorkaLoggerFactory#configure} takes it. */
public class ZorkaLogLevelUnitTest {

    @Test
    public void levelsOfLoggersAreNamedInAnyCaseAndTrimmed() {
        for (String name : Arrays.asList("TRACE", "DEBUG", "INFO", "WARN", "ERROR")) {
            assertEquals(name, ZorkaLogLevel.loggerLevelName(name));
            assertEquals(name, ZorkaLogLevel.loggerLevelName(" " + name.toLowerCase(Locale.ROOT) + "\t"));
        }
    }

    @Test
    public void otherTextsNameNone() {
        for (String text : Arrays.asList("FATAL", "fatal", "LOUD", "4m", "", " ", "WARNING")) {
            assertNull(text, ZorkaLogLevel.loggerLevelName(text));
        }
    }

    @Test
    public void theNameIsAcceptedByConfigureWhateverTheLocaleIs() {
        Locale locale = Locale.getDefault();
        ZorkaLoggerFactory factory = new ZorkaLoggerFactory();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            Properties props = new Properties();
            props.setProperty("log", ZorkaLogLevel.loggerLevelName("info"));
            factory.configure(props);
        } finally {
            Locale.setDefault(locale);
        }
    }
}
