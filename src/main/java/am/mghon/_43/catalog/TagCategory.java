package am.mghon._43.catalog;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public enum TagCategory {
    INTEREST, PACE, BUDGET_BAND, GROUP_TYPE;

    private static final Map<String, TagCategory> BY_CODE = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(TagCategory::name, Function.identity()));

    static TagCategory fromCode(String code) {
        return BY_CODE.get(code);
    }
}
