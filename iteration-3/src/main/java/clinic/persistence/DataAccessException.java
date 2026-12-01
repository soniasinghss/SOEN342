package clinic.persistence;

/** Unchecked wrapper so SQLExceptions don't leak into the domain or UI. */
public class DataAccessException extends RuntimeException {
    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
