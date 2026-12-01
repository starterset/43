package am.mghon._43.catalog;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;

@Service
public class CatalogPricing {
    private final SeasonalRateRepository rates;

    public CatalogPricing(SeasonalRateRepository rates) {
        this.rates = rates;
    }

    public Result resolveForDate(long templateId, LocalDate date) {
        return resolve(templateId, date, date);
    }

    public Result resolveForMonth(long templateId, YearMonth month) {
        return resolve(templateId, month.atDay(1), month.atEndOfMonth());
    }

    private Result resolve(long templateId, LocalDate firstDay, LocalDate lastDay) {
        return rates.findCoveringDate(templateId, firstDay)
                .filter(rate -> !rate.endDate().isBefore(lastDay))
                .<Result>map(rate -> new Price(rate.amountAmd(), rate.id()))
                .orElse(RequestQuote.INSTANCE);
    }

    public enum RequestQuote implements Result {INSTANCE}

    public sealed interface Result permits Price, RequestQuote {
    }

    public record Price(long amd, long rateId) implements Result {
    }
}
