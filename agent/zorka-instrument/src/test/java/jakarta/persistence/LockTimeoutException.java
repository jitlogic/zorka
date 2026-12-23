package jakarta.persistence;

/** Test fake with the six constructors of JPA's own class, each calling the superclass directly. */
public class LockTimeoutException extends PersistenceException {

    private Object entity;

    public LockTimeoutException() {
        super();
    }

    public LockTimeoutException(String message) {
        super(message);
    }

    public LockTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }

    public LockTimeoutException(Throwable cause) {
        super(cause);
    }

    public LockTimeoutException(String message, Throwable cause, Object entity) {
        super(message, cause);
        this.entity = entity;
    }

    public LockTimeoutException(Object entity) {
        super();
        this.entity = entity;
    }

    public Object getEntity() {
        return entity;
    }
}
