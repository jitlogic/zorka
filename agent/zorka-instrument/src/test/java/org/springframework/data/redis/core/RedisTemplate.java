package org.springframework.data.redis.core;

import java.util.List;

/** The four overloads delegate as those of the library do. */
public class RedisTemplate {

    public List<Object> executePipelined(SessionCallback session) {
        return executePipelined(session, "serializer");
    }

    public List<Object> executePipelined(SessionCallback session, Object serializer) {
        return session.execute();
    }

    public List<Object> executePipelined(RedisCallback action) {
        return executePipelined(action, "serializer");
    }

    public List<Object> executePipelined(RedisCallback action, Object serializer) {
        return action.doInRedis();
    }
}
