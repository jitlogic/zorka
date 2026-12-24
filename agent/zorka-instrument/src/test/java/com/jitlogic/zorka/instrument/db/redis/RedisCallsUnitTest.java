package com.jitlogic.zorka.instrument.db.redis;

import io.lettuce.core.RedisCommandExecutionException;
import org.junit.Test;
import redis.clients.jedis.exceptions.JedisDataException;
import redis.clients.jedis.exceptions.JedisException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The rules for the two names taken from the client (the status code and the operation), and which exceptions carry a
 * reply in their message.
 */
public class RedisCallsUnitTest {

    @Test
    public void theStatusCodeIsTheLeadingUpperCaseWordOfAnErrorReply() {
        assertEquals("ERR", RedisCalls.statusCode("ERR unknown command"));
        assertEquals("WRONGTYPE", RedisCalls.statusCode("WRONGTYPE"));
        assertNull(RedisCalls.statusCode("Command timed out"));
        assertNull(RedisCalls.statusCode("ERR: with a colon"));
        assertNull(RedisCalls.statusCode(" ERR"));
        assertNull(RedisCalls.statusCode(""));
        assertNull(RedisCalls.statusCode(null));
    }

    @Test
    public void theExceptionsOfAnErrorReplyHideTheirMessages() {
        class Busy extends RedisCommandExecutionException {
            Busy() {
                super("BUSY running a script");
            }
        }
        assertTrue(RedisCalls.isErrorReply(new Busy()));
        assertTrue(RedisCalls.isErrorReply(new JedisDataException("ERR unknown command 'x'")));
        assertEquals("BUSY", RedisCalls.replyCode(new Busy()));
        assertFalse(RedisCalls.isErrorReply(new JedisException("Could not get a resource from the pool")));
        assertNull(RedisCalls.replyCode(new IllegalStateException("ERR not a reply")));
    }

    @Test
    public void theOperationIsTheCommandNameInUpperCaseOrOther() {
        assertEquals("GET", RedisCalls.operation("get"));
        assertEquals("FT.SEARCH", RedisCalls.operation("ft.search"));
        assertEquals("JSON_SET-1", RedisCalls.operation("JSON_SET-1"));
        assertEquals("other", RedisCalls.operation("GET secret"));
        assertEquals("other", RedisCalls.operation(""));
        assertEquals("other", RedisCalls.operation(null));
        StringBuilder longest = new StringBuilder();
        for (int i = 0; i < 64; i++) {
            longest.append('A');
        }
        assertEquals(longest.toString(), RedisCalls.operation(longest.toString()));
        assertEquals("other", RedisCalls.operation(longest.append('A').toString()));
    }
}
