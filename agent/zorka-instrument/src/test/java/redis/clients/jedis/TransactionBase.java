package redis.clients.jedis;

import java.util.ArrayList;
import java.util.List;

/** 4.3 shape. */
public class TransactionBase extends Queable {

    protected final Connection connection;

    public TransactionBase(Connection connection) {
        this.connection = connection;
    }

    public List<Object> exec() {
        connection.getOne();
        return new ArrayList<Object>();
    }

    public String discard() {
        connection.getOne();
        return "OK";
    }
}
