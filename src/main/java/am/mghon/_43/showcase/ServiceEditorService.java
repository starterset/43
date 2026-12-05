package am.mghon._43.showcase;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.TranslationStatus.*;
import static am.mghon._43.foundation.EditorRevision.revision;

@Service
@Transactional(readOnly = true)
public class ServiceEditorService {
    private final ServiceTemplateRepository templates;
    private final ServiceTranslationRepository translations;

    ServiceEditorService(ServiceTemplateRepository templates, ServiceTranslationRepository translations) {
        this.templates = templates;
        this.translations = translations;
    }

    static String sharedRevision(ServiceTemplate template) {
        return revision(template.serviceKey(), template.displayOrder());
    }

    static String translationRevision(Optional<TranslationValues> values) {
        return values.map(value -> {
            Copy copy = value.copy();
            return revision(value.status(), Optional.ofNullable(copy.title()), Optional.ofNullable(copy.summary()),
                    Optional.ofNullable(copy.description()), Optional.ofNullable(copy.callToAction()));
        }).orElseGet(() -> revision());
    }

    private static void requireOriginal(String original, String current) {
        if (!current.equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
    }

    private static void validatePublication(ServiceTemplate template, Copy copy) {
        List<String> missing = new ArrayList<>();
        if (blank(template.serviceKey())) {
            missing.add("serviceKey");
        }
        if (blank(copy.title())) {
            missing.add("title");
        }
        if (blank(copy.summary())) {
            missing.add("summary");
        }
        if (blank(copy.description())) {
            missing.add("description");
        }
        if (blank(copy.callToAction())) {
            missing.add("callToAction");
        }
        if (!missing.isEmpty()) {
            throw new CatalogEditException(REQUIRED_FOR_PUBLICATION, missing);
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    List<ServiceTemplate> list() {
        return templates.findAllByOrderByDisplayOrderAscIdAsc();
    }

    ServiceTemplate template(long id) {
        return templates.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    Optional<TranslationValues> translation(long id, TourLanguage language) {
        template(id);
        return currentTranslation(id, language).map(TranslationValues::from);
    }

    @Transactional
    long create(String key, int order) {
        if (blank(key)) {
            throw new CatalogEditException(INVALID_VALUE, "serviceKey");
        }
        try {
            return templates.saveAndFlush(new ServiceTemplate(key, order)).id();
        } catch (DataIntegrityViolationException error) {
            if (error.getCause() instanceof ConstraintViolationException violation
                    && "service_template_service_key_key".equals(violation.getConstraintName())) {
                throw new CatalogEditException(DUPLICATE_SERVICE_KEY);
            }
            throw error;
        }
    }

    @Transactional
    void updateShared(long id, String original, int order) {
        ServiceTemplate template = lockTemplate(id);
        requireOriginal(original, sharedRevision(template));
        // Display order is always an integer and the service key is fixed after creation.
        template.changeDisplayOrder(order);
    }

    @Transactional
    void saveTranslation(long id, TourLanguage language, String original, Copy copy) {
        ServiceTemplate template = lockTemplate(id);
        var current = currentTranslation(id, language);
        requireOriginal(original, translationRevision(current.map(TranslationValues::from)));
        if (current.isEmpty()) {
            translations.save(new ServiceTranslation(template, language, copy.title(), copy.summary(),
                    copy.description(), copy.callToAction()));
            return;
        }

        ServiceTranslation translation = current.orElseThrow();
        if (translation.status() == PUBLISHED) {
            validatePublication(template, copy);
        }
        translation.changeCopy(copy.title(), copy.summary(), copy.description(), copy.callToAction());
    }

    @Transactional
    void transition(long id, TourLanguage language, String original, TranslationStatus target) {
        ServiceTemplate template = lockTemplate(id);
        var current = currentTranslation(id, language);
        requireOriginal(original, translationRevision(current.map(TranslationValues::from)));
        ServiceTranslation translation = current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        TranslationStatus status = translation.status();
        if (target == PUBLISHED && (status == DRAFT || status == WITHDRAWN)) {
            validatePublication(template, TranslationValues.from(translation).copy());
        } else if (target != WITHDRAWN || status != PUBLISHED) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }
        translation.changeStatus(target);
    }

    private Optional<ServiceTranslation> currentTranslation(long id, TourLanguage language) {
        return translations.findByTemplateIdAndLanguage(id, language);
    }

    private ServiceTemplate lockTemplate(long id) {
        return templates.findForUpdateById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    record Copy(String title, String summary, String description, String callToAction) {
    }

    record TranslationValues(TranslationStatus status, Copy copy) {
        static TranslationValues from(ServiceTranslation translation) {
            return new TranslationValues(translation.status(), new Copy(translation.title(), translation.summary(),
                    translation.description(), translation.callToAction()));
        }
    }
}
