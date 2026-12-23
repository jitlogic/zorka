package com.example.jpaapp;

import com.jitlogic.zorka.instrument.db.jdbc.fake.JdbcScenarios;
import jakarta.persistence.EntityManager;

import java.sql.SQLException;

/** The {@code jakarta} EntityManager of the application: a delegator, as proxies are, around one that runs SQL. */
final class JakartaEntities {

    private JakartaEntities() {
    }

    /** A proxy around a delegate around the implementation, which runs its statement on {@code source}. */
    static EntityManager create(Object source, RuntimeException failure) {
        return new Delegator(new Delegator(new Impl(source, failure)));
    }

    static final class Delegator implements EntityManager {

        private final EntityManager next;

        Delegator(EntityManager next) {
            this.next = next;
        }

        @Override
        public <T> T find(Class<T> entityClass, Object primaryKey) {
            return next.find(entityClass, primaryKey);
        }

        @Override
        public <T> T find(Class<T> entityClass, Object primaryKey, Object lockMode) {
            return next.find(entityClass, primaryKey, lockMode);
        }

        @Override
        public <T> T getReference(Class<T> entityClass, Object primaryKey) {
            return next.getReference(entityClass, primaryKey);
        }

        @Override
        public void persist(Object entity) {
            next.persist(entity);
        }

        @Override
        public <T> T merge(T entity) {
            return next.merge(entity);
        }

        @Override
        public void remove(Object entity) {
            next.remove(entity);
        }

        @Override
        public void refresh(Object entity) {
            next.refresh(entity);
        }

        @Override
        public void lock(Object entity, Object lockMode) {
            next.lock(entity, lockMode);
        }

        @Override
        public void flush() {
            next.flush();
        }
    }

    static final class Impl implements EntityManager {

        private final Object source;
        private final RuntimeException failure;

        Impl(Object source, RuntimeException failure) {
            this.source = source;
            this.failure = failure;
        }

        private void sql(String kind, String sql) {
            try {
                JdbcScenarios.run(source, kind, sql, 1);
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
            if (failure != null) {
                throw failure;
            }
        }

        private void select() {
            sql("executeQuery()", "SELECT a FROM t WHERE id = ?");
        }

        private void update() {
            sql("executeUpdate()", "UPDATE t SET a = ?");
        }

        @Override
        public <T> T find(Class<T> entityClass, Object primaryKey) {
            return find(entityClass, primaryKey, null);
        }

        @Override
        public <T> T find(Class<T> entityClass, Object primaryKey, Object lockMode) {
            select();
            return entityClass.cast(primaryKey);
        }

        @Override
        public <T> T getReference(Class<T> entityClass, Object primaryKey) {
            select();
            return entityClass.cast(primaryKey);
        }

        @Override
        public void persist(Object entity) {
            update();
        }

        @Override
        public <T> T merge(T entity) {
            // an operation of the implementation that uses another one
            persist(entity);
            update();
            return entity;
        }

        @Override
        public void remove(Object entity) {
            update();
        }

        @Override
        public void refresh(Object entity) {
            select();
        }

        @Override
        public void lock(Object entity, Object lockMode) {
            select();
        }

        @Override
        public void flush() {
            update();
        }
    }

    static Object run(Object entities, String op) {
        EntityManager em = (EntityManager) entities;
        switch (op) {
            case "find":
                return em.find(String.class, "1");
            case "getReference":
                return em.getReference(String.class, "1");
            case "persist":
                em.persist("e");
                return null;
            case "merge":
                return em.merge("e");
            case "remove":
                em.remove("e");
                return null;
            case "refresh":
                em.refresh("e");
                return null;
            case "lock":
                em.lock("e", "OPTIMISTIC");
                return null;
            case "flush":
                em.flush();
                return null;
            default:
                throw new IllegalArgumentException(op);
        }
    }

    static Object lockException(String kind, int constructor, Throwable cause) {
        switch (kind) {
            case "optimistic":
                switch (constructor) {
                    case 0:
                        return new jakarta.persistence.OptimisticLockException();
                    case 1:
                        return new jakarta.persistence.OptimisticLockException("m");
                    case 2:
                        return new jakarta.persistence.OptimisticLockException("m", cause);
                    case 3:
                        return new jakarta.persistence.OptimisticLockException(cause);
                    case 4:
                        return new jakarta.persistence.OptimisticLockException("m", cause, "entity");
                    default:
                        return new jakarta.persistence.OptimisticLockException((Object) "entity");
                }
            case "pessimistic":
                switch (constructor) {
                    case 0:
                        return new jakarta.persistence.PessimisticLockException();
                    case 1:
                        return new jakarta.persistence.PessimisticLockException("m");
                    case 2:
                        return new jakarta.persistence.PessimisticLockException("m", cause);
                    case 3:
                        return new jakarta.persistence.PessimisticLockException(cause);
                    case 4:
                        return new jakarta.persistence.PessimisticLockException("m", cause, "entity");
                    default:
                        return new jakarta.persistence.PessimisticLockException((Object) "entity");
                }
            case "timeout":
                switch (constructor) {
                    case 0:
                        return new jakarta.persistence.LockTimeoutException();
                    case 1:
                        return new jakarta.persistence.LockTimeoutException("m");
                    case 2:
                        return new jakarta.persistence.LockTimeoutException("m", cause);
                    case 3:
                        return new jakarta.persistence.LockTimeoutException(cause);
                    case 4:
                        return new jakarta.persistence.LockTimeoutException("m", cause, "entity");
                    default:
                        return new jakarta.persistence.LockTimeoutException((Object) "entity");
                }
            default:
                throw new IllegalArgumentException(kind);
        }
    }
}
