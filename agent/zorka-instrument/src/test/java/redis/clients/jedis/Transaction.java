package redis.clients.jedis;

import java.util.List;

/** 4.3 shape. */
public class Transaction extends TransactionBase {

    public Transaction(Connection connection) {
        super(connection);
    }

    @Override
    public List<Object> exec() {
        return super.exec();
    }

    @Override
    public String discard() {
        return super.discard();
    }
}
