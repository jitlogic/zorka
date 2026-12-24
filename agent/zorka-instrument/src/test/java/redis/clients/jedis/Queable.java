package redis.clients.jedis;

import java.util.LinkedList;
import java.util.Queue;

/** 4.3 shape. */
public class Queable {

    private final Queue<Object> pipelinedResponses = new LinkedList<Object>();

    protected void queue() {
        pipelinedResponses.add("QUEUED");
    }

    protected void clear() {
        pipelinedResponses.clear();
    }
}
