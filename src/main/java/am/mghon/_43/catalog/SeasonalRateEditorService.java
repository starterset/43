package am.mghon._43.catalog;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.UUID;

import static am.mghon._43.catalog.CatalogEditException.Code.*;

@Service
@Transactional
public class SeasonalRateEditorService {
    private final TourTemplateRepository templates;
    private final SeasonalRateRepository rates;

    public SeasonalRateEditorService(TourTemplateRepository templates, SeasonalRateRepository rates) {
        this.templates = templates;
        this.rates = rates;
    }

    private static void validate(RateValues values) {
        if (values.startDate() == null || values.endDate() == null || values.startDate().isAfter(values.endDate())) {
            throw new CatalogEditException(INVALID_VALUE, "startDate", "endDate");
        }
        if (values.amountAmd() == null || values.amountAmd() < 0) {
            throw new CatalogEditException(INVALID_VALUE, "amountAmd");
        }
    }

    public long createRate(long templateId, RateValues values) {
        TourTemplate template = lockTemplate(templateId);
        validate(values);
        return saveRate(new SeasonalRate(template, values.startDate(), values.endDate(), values.amountAmd()));
    }

    public void updateRate(long templateId, UUID ratePublicId, RateValues original, RateValues values) {
        SeasonalRate rate = lockCurrentRate(templateId, ratePublicId, original);
        validate(values);
        rate.changeRate(values.startDate(), values.endDate(), values.amountAmd());
        saveRate(rate);
    }

    public void deleteRate(long templateId, UUID ratePublicId, RateValues original) {
        rates.delete(lockCurrentRate(templateId, ratePublicId, original));
    }

    private SeasonalRate lockCurrentRate(long templateId, UUID ratePublicId, RateValues original) {
        lockTemplate(templateId);
        SeasonalRate rate = rates.findByTemplateIdAndPublicId(templateId, ratePublicId)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        if (!RateValues.from(rate).equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        return rate;
    }

    private TourTemplate lockTemplate(long templateId) {
        // Serialize a template's rate writes before the database checks the exclusion constraint.
        return templates.findForUpdateById(templateId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    private long saveRate(SeasonalRate rate) {
        try {
            return rates.saveAndFlush(rate).id();
        } catch (DataIntegrityViolationException error) {
            // PostgreSQL's exclusion-violation SQLSTATE identifies seasonal_rate_no_overlap,
            // the sole exclusion constraint on seasonal_rate.
            if (error.getMostSpecificCause() instanceof SQLException sql && "23P01".equals(sql.getSQLState())) {
                throw new CatalogEditException(RATE_OVERLAP, "startDate", "endDate");
            }
            throw error;
        }
    }

    public record RateValues(LocalDate startDate, LocalDate endDate, Long amountAmd) {
        public static RateValues from(SeasonalRate rate) {
            return new RateValues(rate.startDate(), rate.endDate(), rate.amountAmd());
        }
    }
}
