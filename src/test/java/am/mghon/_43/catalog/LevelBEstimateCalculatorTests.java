package am.mghon._43.catalog;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LevelBEstimateCalculatorTests {
    private final LevelBEstimateCalculator calculator = new LevelBEstimateCalculator();

    @Test
    void shouldApplyMultipleDeltasOncePerPackageAndRoundPerPersonHalfUp() {
        var price = price(100_000, List.of(-15_000L, 7_002L));

        assertThat(price.amd()).isEqualTo(92_002);
        assertThat(price.perPersonAmd(4)).isEqualTo(23_001);
    }

    @Test
    void shouldRoundPerPersonHalfUpForHistoricalTravelerCounts() {
        assertThat(price(1500, List.of()).perPersonAmd(1000)).isEqualTo(2);
        assertThat(price(1499, List.of()).perPersonAmd(1000)).isEqualTo(1);
    }

    @Test
    void shouldFloorNetNegativeTotalAtZero() {
        var price = price(10_000, List.of(-15_000L, 3_000L));

        assertThat(price.amd()).isZero();
        assertThat(price.perPersonAmd(4)).isZero();
    }

    @Test
    void shouldRestorePriorPriceWhenAnOptionIsRemoved() {
        var prior = price(100_000, List.of(7_002L));
        assertThat(prior.amd()).isEqualTo(107_002);
        assertThat(prior.perPersonAmd(4)).isEqualTo(26_751);
        assertThat(price(100_000, List.of(-15_000L, 7_002L)).amd()).isEqualTo(92_002);

        assertThat(price(100_000, List.of(7_002L))).isEqualTo(prior);
        assertThat(price(100_000, List.of()).amd()).isEqualTo(100_000);
    }

    @Test
    void shouldPreserveChoicesAndRequestQuoteWhenBaseIsUnknown() {
        var choices = List.of(7_002L, -15_000L, 0L, 0L);

        assertThat(calculator.calculate(null, choices))
                .isEqualTo(new LevelBEstimateCalculator.RequestQuote(choices));
    }

    @Test
    void shouldKeepBasePriceWhenDeltaIsZero() {
        var price = price(100_000, List.of(0L));

        assertThat(price.amd()).isEqualTo(100_000);
        assertThat(price.selectedDeltasAmd()).containsExactly(0L);
    }

    @Test
    void shouldCalculateSameAmountRegardlessOfSelectionOrder() {
        assertThat(price(10_000, List.of(3_000L, -15_000L)).amd())
                .isEqualTo(price(10_000, List.of(-15_000L, 3_000L)).amd());
        assertThat(price(Long.MAX_VALUE, List.of(1L, -1L)).amd())
                .isEqualTo(price(Long.MAX_VALUE, List.of(-1L, 1L)).amd())
                .isEqualTo(Long.MAX_VALUE);
    }

    private LevelBEstimateCalculator.Price price(long baseAmd, List<Long> deltasAmd) {
        return (LevelBEstimateCalculator.Price) calculator.calculate(baseAmd, deltasAmd);
    }
}
