package am.mghon._43.catalog;

import org.hibernate.exception.ConstraintViolationException;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public final class CatalogEditException extends RuntimeException {
    private final Code code;
    private final List<String> fields;

    public CatalogEditException(Code code, String... fields) {
        this(code, List.of(fields));
    }

    public CatalogEditException(Code code, List<String> fields) {
        super(code.name());
        this.code = code;
        this.fields = List.copyOf(fields);
    }

    public static Optional<String> foreignKeyConstraint(Throwable error) {
        String constraint = null;
        boolean foreignKey = false;
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof ConstraintViolationException violation && violation.getConstraintName() != null) {
                constraint = violation.getConstraintName();
            }
            if (current instanceof SQLException sql && "23503".equals(sql.getSQLState())) {
                foreignKey = true;
                if (constraint == null && sql.getMessage() != null) {
                    constraint = sql.getMessage();
                }
            }
        }
        return foreignKey ? Optional.of(constraint == null ? "" : constraint.toLowerCase(Locale.ROOT)) : Optional.empty();
    }

    public Code code() {
        return code;
    }

    public List<String> fields() {
        return fields;
    }

    public enum Code {
        NOT_FOUND, STALE_EDIT, INVALID_VALUE, DUPLICATE_TAG_CODE, DUPLICATE_TAG_TYPE_CODE,
        INVALID_TRANSITION, REQUIRED_FOR_PUBLICATION, CAPTION_CONFLICT,
        RATE_OVERLAP, DUPLICATE_SERVICE_KEY, DUPLICATE_OPTION_KEY, OPTION_ACTIVITY, ITINERARY_REFERENCE, DELETE_BLOCKED
    }
}
