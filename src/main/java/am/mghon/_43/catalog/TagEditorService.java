package am.mghon._43.catalog;

import am.mghon._43.foundation.EditorRevision;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.foundation.EditorRevision.revision;

@Service
public class TagEditorService {
    private final TagRepository tags;
    private final TagTypeRepository tagTypes;
    private final TransactionOperations writeTx;

    public TagEditorService(TagRepository tags, TagTypeRepository tagTypes,
                            ObjectProvider<PlatformTransactionManager> transactionManager) {
        this.tags = tags;
        this.tagTypes = tagTypes;
        PlatformTransactionManager manager = transactionManager.getIfAvailable();
        this.writeTx = manager == null ? TransactionOperations.withoutTransaction() : new TransactionTemplate(manager);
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

    private static CatalogEditException translateDeleteViolation(DataIntegrityViolationException error) {
        var constraint = CatalogEditException.foreignKeyConstraint(error);
        if (constraint.isEmpty()) {
            throw error;
        }
        String name = constraint.get();
        if (name.contains("tour_template_tag")) {
            return new CatalogEditException(DELETE_BLOCKED, "tourTemplates");
        }
        if (name.contains("questionnaire_profile_mapping")) {
            return new CatalogEditException(DELETE_BLOCKED, "optionMappings");
        }
        if (name.contains("questionnaire_scoring_weight")) {
            return new CatalogEditException(DELETE_BLOCKED, "scoringWeights");
        }
        return new CatalogEditException(DELETE_BLOCKED, "tourTemplates");
    }

    @Transactional
    public long createTag(String code, TagCategory category, TagLabels labels) {
        return createTagInCategory(code, category == null ? null : category.name(), labels);
    }

    @Transactional
    public long createTagInCategory(String code, String category, TagLabels labels) {
        if (code == null || code.isBlank() || code.length() > 100) {
            throw new CatalogEditException(INVALID_VALUE, "code");
        }
        if (category == null || TagCategory.PACE.name().equals(category) || !tagTypes.existsByCode(category)) {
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

    @Transactional
    public void createTagType(String code, TagLabels labels) {
        if (code == null || code.length() > 100 || !code.matches(TagType.CODE_PATTERN)) {
            throw new CatalogEditException(INVALID_VALUE, "code");
        }
        validateLabels(labels);
        if (tagTypes.existsByCode(code)) {
            throw new CatalogEditException(DUPLICATE_TAG_TYPE_CODE, "code");
        }
        try {
            tagTypes.saveAndFlush(new TagType(code, labels.hy(), labels.en(), labels.ru()));
        } catch (DataIntegrityViolationException error) {
            if (error.getCause() instanceof ConstraintViolationException violation
                    && "tag_type_code_key".equals(violation.getConstraintName())) {
                throw new CatalogEditException(DUPLICATE_TAG_TYPE_CODE, "code");
            }
            throw error;
        }
    }

    @Transactional
    public void updateTag(long tagId, TagLabels original, TagLabels labels) {
        Tag tag = tags.findForUpdateById(tagId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        if (!TagLabels.from(tag).equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        validateLabels(labels);
        tag.changeLabels(labels.hy(), labels.en(), labels.ru());
    }

    @Transactional(readOnly = true)
    public TagDeletePreview deletePreview(long tagId, TourLanguage language) {
        Tag tag = tags.findById(tagId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        var snapshot = inspectTag(tag);
        return new TagDeletePreview(tag.id(), tag.code(), tag.label(language),
                tag.category() == TagCategory.PACE, snapshot.revision(), snapshot.dependencies());
    }

    public void deleteTag(long tagId, String submittedRevision) {
        try {
            writeTx.executeWithoutResult(status -> {
                Tag tag = tags.findForUpdateById(tagId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
                if (tag.category() == TagCategory.PACE) {
                    throw new CatalogEditException(DELETE_BLOCKED, "fixedTag");
                }
                var snapshot = inspectTag(tag);
                if (!EditorRevision.matches(submittedRevision, snapshot.revision())) {
                    throw new CatalogEditException(STALE_EDIT);
                }
                if (!snapshot.dependencies().isEmpty()) {
                    throw new CatalogEditException(DELETE_BLOCKED, snapshot.dependencies());
                }
                if (tags.deleteByIdReturningCount(tagId) != 1) {
                    throw new CatalogEditException(NOT_FOUND);
                }
            });
        } catch (DataIntegrityViolationException error) {
            throw translateDeleteViolation(error);
        }
    }

    private TagSnapshot inspectTag(Tag tag) {
        long tagId = tag.id();
        String code = tag.code();
        List<Long> templateIds = tags.findReferencingTemplateIds(tagId);
        List<Long> optionMappingIds = tags.findReferencingOptionMappingIds(code);
        boolean hasScoringWeight = tags.hasScoringWeight(code);
        var dependencies = new ArrayList<String>();
        if (!templateIds.isEmpty()) {
            dependencies.add("tourTemplates");
        }
        if (!optionMappingIds.isEmpty()) {
            dependencies.add("optionMappings");
        }
        if (hasScoringWeight) {
            dependencies.add("scoringWeights");
        }
        String rev = revision(
                "tag",
                tagId,
                code,
                tag.categoryCode(),
                tag.label(TourLanguage.HY),
                tag.label(TourLanguage.EN),
                tag.label(TourLanguage.RU),
                templateIds,
                optionMappingIds,
                hasScoringWeight);
        return new TagSnapshot(rev, List.copyOf(dependencies));
    }

    private record TagSnapshot(String revision, List<String> dependencies) {
    }

    public record TagDeletePreview(long id, String code, String label, boolean fixedPace,
                                   String revision, List<String> dependencies) {
        public boolean canDelete() {
            return !fixedPace && dependencies.isEmpty();
        }
    }

    public record TagLabels(String hy, String en, String ru) {
        public static TagLabels from(Tag tag) {
            return new TagLabels(tag.label(TourLanguage.HY), tag.label(TourLanguage.EN), tag.label(TourLanguage.RU));
        }
    }
}
