package redis.clients.jedis;

import java.util.ArrayList;
import java.util.List;

/** 4.3 shape. */
public class Pipeline extends Queable {

    protected final Connection connection;

    public Pipeline(Connection connection) {
        this.connection = connection;
    }

    public void set(String key, String value) {
        queue();
    }

    public void sync() {
        try {
            connection.getOne();
        } finally {
            clear();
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
