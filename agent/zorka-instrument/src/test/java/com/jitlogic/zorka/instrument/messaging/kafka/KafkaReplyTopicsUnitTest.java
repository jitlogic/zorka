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
package com.jitlogic.zorka.instrument.messaging.kafka;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class KafkaReplyTopicsUnitTest {

    @Test
    public void aRegisteredNameIsAReplyTopicAndOthersAreNot() {
        KafkaReplyTopics r = new KafkaReplyTopics();

        assertFalse(r.isReply("replies"));
        r.register("replies");

        assertTrue(r.isReply("replies"));
        assertFalse(r.isReply("orders"));
    }

    @Test
    public void nullAndEmptyNamesAreIgnored() {
        KafkaReplyTopics r = new KafkaReplyTopics();

        r.register(null);
        r.register("");

        assertFalse(r.isReply(null));
        assertFalse(r.isReply(""));
    }

    @Test
    public void atMost256NamesAreKeptAndLaterOnesAreNotAdded() {
        KafkaReplyTopics r = new KafkaReplyTopics();
        for (int i = 0; i < 300; i++) {
            r.register("reply-" + i);
        }

        assertTrue(r.isReply("reply-0"));
        assertTrue(r.isReply("reply-255"));
        assertFalse(r.isReply("reply-256"));
        assertFalse(r.isReply("reply-299"));
        r.register("reply-0");
        assertTrue("a known name stays", r.isReply("reply-0"));
    }
}
