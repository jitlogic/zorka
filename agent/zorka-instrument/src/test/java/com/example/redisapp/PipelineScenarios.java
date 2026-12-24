package com.example.redisapp;

import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** {@code executePipelined} of Spring Data Redis over the client fakes. */
public final class PipelineScenarios {

    private PipelineScenarios() {
    }

    private static List<Object> replies(int width) {
        return new ArrayList<Object>(Collections.<Object>nCopies(width, "OK"));
    }

    /** {@code width} {@code SET}s queued on a Jedis pipeline that the callback syncs; returns the number of replies. */
    public static int jedis(Object jedis, int width, boolean session) {
        if (session) {
            SessionCallback callback = () -> {
                JedisScenarios.pipeline(jedis, width, false);
                return replies(width);
            };
            return new StringRedisTemplate().executePipelined(callback).size();
        }
        RedisCallback callback = () -> {
            JedisScenarios.pipeline(jedis, width, false);
            return replies(width);
        };
        return new StringRedisTemplate().executePipelined(callback).size();
    }

    /** {@code width} {@code SET}s dispatched on a Lettuce connection inside the callback. */
    public static int lettuce(Object connection, int width) {
        RedisCallback callback = () -> {
            for (int i = 0; i < width; i++) {
                LettuceScenarios.dispatch(connection, LettuceScenarios.command("SET"));
            }
            return replies(width);
        };
        return new StringRedisTemplate().executePipelined(callback).size();
    }

    public static Object failing(RuntimeException failure) {
        RedisCallback callback = () -> {
            throw failure;
        };
        return new StringRedisTemplate().executePipelined(callback);
    }
}
