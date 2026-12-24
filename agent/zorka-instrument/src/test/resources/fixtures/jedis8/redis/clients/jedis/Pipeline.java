package redis.clients.jedis;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;

/** 8.0 shape: the queue is a field of the class itself. */
public class Pipeline {

    private final Queue<Object> pipelinedResponses = new LinkedList<Object>();
    protected final Connection connection;

    public Pipeline(Connection connection) {
        this.connection = connection;
    }

    public void set(String key, String value) {
        pipelinedResponses.add("QUEUED");
    }

    public void sync() {
        try {
            connection.getOne();
        } finally {
            pipelinedResponses.clear();
        }
    }

    public List<Object> syncAndReturnAll() {
        sync();
        return new ArrayList<Object>();
    }

    public void close() {
        sync();
    }
}
