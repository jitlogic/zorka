package jakarta.persistence;

/** Test fake with the six constructors of JPA's own class, each calling the superclass directly. */
public class PessimisticLockException extends PersistenceException {

    private Object entity;

    public PessimisticLockException() {
        super();
    }

    public PessimisticLockException(String message) {
        super(message);
    }

    public PessimisticLockException(String message, Throwable cause) {
        super(message, cause);
    }

    public PessimisticLockException(Throwable cause) {
        super(cause);
    }

    public PessimisticLockException(String message, Throwable cause, Object entity) {
        super(message, cause);
        this.entity = entity;
    }

    public PessimisticLockException(Object entity) {
        super();
        this.entity = entity;
    }

    public Object getEntity() {
        return entity;
    }
}
