package org.springframework.data.redis.core;

import java.util.List;

/** Fake: the callback answers the replies of the pipeline that the template returns. */
public interface RedisCallback {
    List<Object> doInRedis();
}
