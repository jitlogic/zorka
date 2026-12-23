/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.instrument.db.DbOperations;

import java.util.ArrayList;
import java.util.List;

/**
 * What is known about a statement: its connection, the SQL it was prepared with and the batch collected so far. Only
 * the batch and the mark of the last execution change; it is not synchronized, as one thread at a time uses a
 * statement.
 */
public final class StatementInfo {

    /** Most distinct {@code addBatch(String)} texts kept of one batch. */
    static final int MAX_BATCH_TEXTS = 16;

    private final ConnectionInfo connection;
    private final String sql;
    private final String operation;

    private int batchCount;
    private List<String> batchTexts;
    /** Operation all texts of the batch have in common; null before the first text and once they differ. */
    private String textOperation;
    private boolean executed;
    private String executedSql;

    /** @param sql text the statement was prepared with; null for a plain or unknown one */
    StatementInfo(ConnectionInfo connection, String sql) {
        this.connection = connection;
        this.sql = sql;
        this.operation = DbOperations.of(sql);
    }

    public ConnectionInfo connection() {
        return connection;
    }

    /** @return the text the statement was prepared with; null for a plain statement and when it is not known */
    public String sql() {
        return sql;
    }

    /** @return {@code db.operation.name} of {@link #sql()}; {@code other} without one */
    public String operation() {
        return operation;
    }

    /** The statement's own execution has returned: a result set it hands out now is that execution's. */
    void executed(String text) {
        executed = true;
        executedSql = text;
    }

    /** An execution of the statement begins: what it hands out until it returns is not the earlier one's. */
    void executing() {
        executed = false;
        executedSql = null;
    }

    /** @return true when the statement's last execution, as the outermost one, has returned */
    boolean isExecuted() {
        return executed;
    }

    /** @return the text of that execution, which {@link #sql()} does not have for a plain statement; may be null */
    String executedSql() {
        return executedSql;
    }

    /** @return number of {@code addBatch} calls since the last execution or {@code clearBatch} */
    public int batchCount() {
        return batchCount;
    }

    /** @param text argument of {@code addBatch(String)}; null for {@code addBatch()} */
    void addBatch(String text) {
        batchCount++;
        if (text == null) {
            return;
        }
        String op = DbOperations.of(text);
        if (batchTexts == null) {
            batchTexts = new ArrayList<String>();
            textOperation = op;
        } else if (!op.equals(textOperation)) {
            textOperation = null;
        }
        if (batchTexts.size() < MAX_BATCH_TEXTS && !batchTexts.contains(text)) {
            batchTexts.add(text);
        }
    }

    void resetBatch() {
        batchCount = 0;
        batchTexts = null;
        textOperation = null;
    }

    /** @return {@code db.operation.name} of executing the batch: that of a plain execution below 2 statements */
    String batchOperation() {
        String op = sql == null && batchTexts != null ? textOperation : operation;
        return batchCount < 2 ? op : DbOperations.batch(op);
    }

    /** @return the prepared text, else the distinct texts of the batch joined by {@code "; "}; null without any */
    String batchText() {
        return sql != null || batchTexts == null ? sql : String.join("; ", batchTexts);
    }
}
