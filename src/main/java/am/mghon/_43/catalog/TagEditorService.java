package am.mghon._43.catalog;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static am.mghon._43.catalog.CatalogEditException.Code.*;

@Service
@Transactional
public class TagEditorService {
    private final TagRepository tags;

    public TagEditorService(TagRepository tags) {
        this.tags = tags;
    }

    private static void validateLabels(TagLabels labels) {
        List<String> invalid = new ArrayList<>();
        if (labels.hy() == null || labels.hy().isBlank()) {
            invalid.add("hy");
        }
        if (labels.en() == null || labels.en().isBlank()) {
            invalid.add("en");
        }
        if (labels.ru() == null || labels.ru().isBlank()) {
            invalid.add("ru");
        }
        if (!invalid.isEmpty()) {
            throw new CatalogEditException(INVALID_VALUE, invalid);
        }
    }

    public long createTag(String code, TagCategory category, TagLabels labels) {
        if (code == null || code.isBlank() || code.length() > 100) {
            throw new CatalogEditException(INVALID_VALUE, "code");
        }
        if (category == null || category == TagCategory.PACE) {
            throw new CatalogEditException(INVALID_VALUE, "category");
        }
        if (Arrays.stream(TourPace.values()).anyMatch(pace -> pace.tagCode().equals(code))) {
            throw new CatalogEditException(DUPLICATE_TAG_CODE, "code");
        }
        validateLabels(labels);
        try {
            return tags.saveAndFlush(new Tag(code, category, labels.hy(), labels.en(), labels.ru())).id();
        } catch (DataIntegrityViolationException error) {
            if (error.getCause() instanceof ConstraintViolationException violation
                    && "tag_code_key".equals(violation.getConstraintName())) {
                throw new CatalogEditException(DUPLICATE_TAG_CODE, "code");
            }
            throw error;
        }
    }

    public void updateTag(long tagId, TagLabels original, TagLabels labels) {
        Tag tag = tags.findForUpdateById(tagId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        if (!TagLabels.from(tag).equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        validateLabels(labels);
        tag.changeLabels(labels.hy(), labels.en(), labels.ru());
    }

    public record TagLabels(String hy, String en, String ru) {
        public static TagLabels from(Tag tag) {
            return new TagLabels(tag.label(TourLanguage.HY), tag.label(TourLanguage.EN), tag.label(TourLanguage.RU));
        }
    }
}
