package jakarta.persistence;

/** Test fake with the six constructors of JPA's own class, each calling the superclass directly. */
public class OptimisticLockException extends PersistenceException {

    private Object entity;

    public OptimisticLockException() {
        super();
    }

    public OptimisticLockException(String message) {
        super(message);
    }

    public OptimisticLockException(String message, Throwable cause) {
        super(message, cause);
    }

    public OptimisticLockException(Throwable cause) {
        super(cause);
    }

    public OptimisticLockException(String message, Throwable cause, Object entity) {
        super(message, cause);
        this.entity = entity;
    }

    public OptimisticLockException(Object entity) {
        super();
        this.entity = entity;
    }

    public Object getEntity() {
        return entity;
    }
}
