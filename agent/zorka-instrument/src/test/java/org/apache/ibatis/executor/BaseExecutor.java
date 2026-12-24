package org.apache.ibatis.executor;

import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;

import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.Callable;

/** Runs the statements: here the work it was given. The 4-argument {@code query} calls the 6-argument one. */
public class BaseExecutor implements Executor {

    private final Callable<?> work;

    public BaseExecutor(Callable<?> work) {
        this.work = work;
    }

    @Override
    public int update(MappedStatement ms, Object parameter) throws SQLException {
        return (Integer) work();
    }

    @Override
    @SuppressWarnings("unchecked")
    public <E> List<E> query(MappedStatement ms, Object parameter, RowBounds rowBounds, ResultHandler resultHandler,
                             CacheKey cacheKey, BoundSql boundSql) throws SQLException {
        return (List<E>) work();
    }

    @Override
    public <E> List<E> query(MappedStatement ms, Object parameter, RowBounds rowBounds, ResultHandler resultHandler)
        throws SQLException {
        return query(ms, parameter, rowBounds, resultHandler, new CacheKey(), new BoundSql());
    }

    @Override
    @SuppressWarnings("unchecked")
    public <E> Cursor<E> queryCursor(MappedStatement ms, Object parameter, RowBounds rowBounds) throws SQLException {
        return (Cursor<E>) work();
    }

    private Object work() throws SQLException {
        try {
            return work.call();
        } catch (SQLException | RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
