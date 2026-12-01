package am.mghon._43.catalog;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Set;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"inquiry.retention.cron=-", "inquiry.notifications.scheduled=false"})
@Testcontainers
@Transactional
@ParameterizedClass
@ValueSource(strings = {"Pacific/Kiritimati", "America/Los_Angeles"})
@ResourceLock(Resources.TIME_ZONE)
class CatalogPricingTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Autowired
    CatalogPricing pricing;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    SeasonalRateRepository rates;
    @Parameter
    String zone;
    private TimeZone originalZone;
    private TourTemplate template;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @BeforeEach
    void setZoneAndCreateTemplate() {
        originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone(zone));
        template = newTemplate();
    }

    @AfterEach
    void restoreZone() {
        TimeZone.setDefault(originalZone);
    }

    @Test
    void shouldPriceBothBoundaryDaysAndRequestQuoteOutsideRate() {
        var rate = addRate("2027-05-02", "2027-05-30", 3_000_000_000L);
        assertThat(date("2027-05-01")).isInstanceOf(CatalogPricing.RequestQuote.class);
        assertThat(date("2027-05-02")).isEqualTo(new CatalogPricing.Price(3_000_000_000L, rate.id()));
        assertThat(date("2027-05-30")).isEqualTo(new CatalogPricing.Price(3_000_000_000L, rate.id()));
        assertThat(date("2027-05-31")).isInstanceOf(CatalogPricing.RequestQuote.class);
    }

    @Test
    void shouldRequestQuoteForOneDayGapBetweenRates() {
        addRate("2027-05-01", "2027-05-10", 150_000);
        addRate("2027-05-12", "2027-05-31", 175_000);
        assertThat(date("2027-05-11")).isInstanceOf(CatalogPricing.RequestQuote.class);
    }

    @Test
    void shouldRequireBothEndsOfMonth() {
        addRate("2027-05-02", "2027-06-29", 150_000);
        assertThat(month("2027-05")).isInstanceOf(CatalogPricing.RequestQuote.class);
        assertThat(month("2027-06")).isInstanceOf(CatalogPricing.RequestQuote.class);
    }

    @Test
    void shouldRequestQuoteWhenAdjacentRatesSplitMonthEvenAtSamePrice() {
        addRate("2027-05-01", "2027-05-15", 150_000);
        addRate("2027-05-16", "2027-05-31", 150_000);
        assertThat(month("2027-05")).isInstanceOf(CatalogPricing.RequestQuote.class);
    }

    @Test
    void shouldRequireLeapDayOnlyInLeapYear() {
        var ordinary = addRate("2027-02-01", "2027-02-28", 180_000);
        addRate("2028-02-01", "2028-02-28", 190_000);
        assertThat(month("2027-02")).isEqualTo(new CatalogPricing.Price(180_000, ordinary.id()));
        assertThat(month("2028-02")).isInstanceOf(CatalogPricing.RequestQuote.class);
    }

    @Test
    void shouldPriceDecemberAndJanuaryCoveredByOneRateAcrossYearBoundary() {
        var rate = addRate("2027-12-01", "2028-01-31", 210_000);
        var expected = new CatalogPricing.Price(210_000, rate.id());
        assertThat(month("2027-12")).isEqualTo(expected);
        assertThat(month("2028-01")).isEqualTo(expected);
        assertThat(month("2028-02")).isInstanceOf(CatalogPricing.RequestQuote.class);
    }

    @Test
    void shouldRequestQuoteForTemplateWithoutRatesEvenWhenAnotherTemplateHasCoverage() {
        rates.save(new SeasonalRate(newTemplate(), LocalDate.parse("2027-05-01"),
                LocalDate.parse("2027-05-31"), 150_000));
        assertThat(date("2027-05-15")).isInstanceOf(CatalogPricing.RequestQuote.class);
        assertThat(month("2027-05")).isInstanceOf(CatalogPricing.RequestQuote.class);
    }

    private TourTemplate newTemplate() {
        return templates.save(new TourTemplate(TourPace.MODERATE, Set.of(), Set.of()));
    }

    private SeasonalRate addRate(String start, String end, long amd) {
        return rates.save(new SeasonalRate(template, LocalDate.parse(start), LocalDate.parse(end), amd));
    }

    private CatalogPricing.Result date(String date) {
        return pricing.resolveForDate(template.id(), LocalDate.parse(date));
    }

    private CatalogPricing.Result month(String month) {
        return pricing.resolveForMonth(template.id(), YearMonth.parse(month));
    }
}
