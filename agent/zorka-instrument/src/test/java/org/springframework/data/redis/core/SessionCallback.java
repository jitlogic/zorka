package org.springframework.data.redis.core;

import java.util.List;

public interface SessionCallback {
    List<Object> execute();
}
