/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.db.redis;

/**
 * Views of client objects for {@code Dyn.as}, with only the members the Probes may read: none returns a key, a value,
 * an argument or the content of a reply. Public, and only JDK types and other views: generated glue cannot implement
 * a non-public interface from another runtime package.
 */
public final class RedisViews {

    private RedisViews() {
    }

    /** Lettuce {@code RedisCommand}. */
    public interface LettuceCommand {
        Keyword getType();

        Output getOutput();

        boolean isDone();
    }

    /** Lettuce {@code ProtocolKeyword}. */
    public interface Keyword {
        String name();
    }

    /** Lettuce {@code CommandOutput}. */
    public interface Output {
        boolean hasError();

        /** @return the error reply; only its first word is used */
        String getError();
    }

    /** Lettuce {@code RedisURI}. */
    public interface RedisUri {
        String getHost();

        int getPort();
    }

    /** Jedis {@code CommandObject}. */
    public interface JedisCommand {
        JedisArguments getArguments();
    }

    /** Jedis {@code CommandArguments}. */
    public interface JedisArguments {
        Rawable getCommand();
    }

    /** Jedis {@code ProtocolCommand}: the command name as it goes on the wire. */
    public interface Rawable {
        byte[] getRaw();
    }
}
