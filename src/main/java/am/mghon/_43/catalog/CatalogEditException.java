package am.mghon._43.catalog;

import java.util.List;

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

    public Code code() {
        return code;
    }

    public List<String> fields() {
        return fields;
    }

    public enum Code {
        NOT_FOUND, STALE_EDIT, INVALID_VALUE, DUPLICATE_TAG_CODE, INVALID_TRANSITION, REQUIRED_FOR_PUBLICATION,
        RATE_OVERLAP, DUPLICATE_SERVICE_KEY, DUPLICATE_OPTION_KEY, OPTION_ACTIVITY
    }
}
