package redis.clients.jedis;

import java.util.ArrayList;
import java.util.List;

/** 8.0 shape: no {@code TransactionBase}. */
public class Transaction {

    protected final Connection connection;

    public Transaction(Connection connection) {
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
