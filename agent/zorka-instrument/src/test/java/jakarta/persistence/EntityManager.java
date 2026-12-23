package jakarta.persistence;

/** Test fake of the operations of JPA's {@code EntityManager} that the agent hooks. */
public interface EntityManager {

    <T> T find(Class<T> entityClass, Object primaryKey);

    <T> T find(Class<T> entityClass, Object primaryKey, Object lockMode);

    <T> T getReference(Class<T> entityClass, Object primaryKey);

    void persist(Object entity);

    <T> T merge(T entity);

    void remove(Object entity);

    void refresh(Object entity);

    void lock(Object entity, Object lockMode);

    void flush();
}
