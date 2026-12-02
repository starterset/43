package am.mghon._43.catalog;

public enum TourPace {
    RELAXED("relaxed"), MODERATE("moderate"), ACTIVE("active");

    private final String tagCode;

    TourPace(String tagCode) {
        this.tagCode = tagCode;
    }

    public String tagCode() {
        return tagCode;
    }
}
