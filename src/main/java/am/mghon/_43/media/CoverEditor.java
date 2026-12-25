package am.mghon._43.media;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.media.MediaPreviewConfirmation.Review;
import am.mghon._43.media.MediaService.CoverChange;
import am.mghon._43.media.MediaService.CoverState;
import am.mghon._43.media.MediaService.CoverText;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static am.mghon._43.catalog.CatalogEditException.Code.STALE_EDIT;

@Component
public class CoverEditor {
    private final MediaPreviewConfirmation confirmation;

    CoverEditor(MediaPreviewConfirmation confirmation) {
        this.confirmation = confirmation;
    }

    public void showCurrent(CoverState current, Model model) {
        current.detail().ifPresent(cover -> model.addAttribute("cover", cover));
        var published = current.publishedText();
        model.addAttribute("coverAltMissing", published.isEmpty()
                || published.stream().anyMatch(text -> text.altText().isBlank()));
    }

    public void discardOwnerPreviews(String editor, long owner) {
        confirmation.discardOwner(editor, owner);
    }

    public Optional<Review> reviewCreation(String scope, Form form, BindingResult binding, Object values,
                                           String action, String principal, Model model, HttpServletResponse response) {
        UUID formId = form.coverFormId() == null ? UUID.randomUUID() : form.coverFormId();
        model.addAttribute("coverFormId", formId);
        if (cancelCover(action, form.coverConfirmation(), principal, model) || binding.hasErrors()) {
            return Optional.empty();
        }
        return Optional.ofNullable(reviewCover(form, principal, null, List.of(scope, formId, values),
                action, model, response)).filter(Review::readyToSave);
    }

    public Optional<CoverChange> reviewUpdate(String scope, long id, Form form, BindingResult binding, Object values,
                                              String action, String principal, String revision, CoverState current,
                                              Model model, HttpServletResponse response) {
        boolean remove = "remove".equals(action);
        boolean canceled = !remove && cancelCover(action, form.coverConfirmation(), principal, model);
        var submitted = form.coverReview() == null ? Map.<TourLanguage, CoverLanguage>of() : form.coverReview();
        var reviewed = current.publishedText().stream()
                .map(text -> submitted.containsKey(text.language())
                        ? submitted.get(text.language()).text(text.language()) : text)
                .toList();
        if (form.revision() != null && !binding.hasFieldErrors("revision")
                && !EditorRevision.matches(form.revision(), revision)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        if (canceled) {
            return Optional.empty();
        }
        if (!binding.hasErrors()) {
            boolean uploading = (form.cover() != null && !form.cover().isEmpty())
                    || (form.coverConfirmation() != null && !form.coverConfirmation().isBlank());
            if (remove) {
                if (!uploading && submitted.isEmpty()) {
                    return Optional.of(new CoverChange(null, List.of(), false, true));
                }
                model.addAttribute("coverError", "editor.blog.cover.conflictingActions");
            } else {
                boolean confirming = "confirm".equals(action);
                boolean acknowledged = confirming && reviewed.stream().allMatch(text ->
                        submitted.containsKey(text.language()) && submitted.get(text.language()).isAcknowledged());
                boolean previewOnly = current.detail().isPresent() && uploading
                        && (!confirming || (!reviewed.isEmpty() && !acknowledged));
                if (previewOnly && confirming) {
                    model.addAttribute("coverError", "editor.blog.cover.acknowledgmentRequired");
                }
                var metadata = reviewed.stream().map(text -> List.of(text.language(), text.altText(), text.caption()))
                        .toList();
                var review = reviewCover(form, principal, id, List.of(scope, values, metadata),
                        previewOnly ? "preview" : action, model, response);
                if (review != null && review.readyToSave()) {
                    return Optional.of(new CoverChange(review.approved(), reviewed, acknowledged, false));
                }
            }
        }
        if (!remove && !model.containsAttribute("coverPreview")) {
            confirmation.previewUrl(form.coverConfirmation(), principal).ifPresent(url -> {
                response.setHeader("Cache-Control", "private, no-store");
                model.addAttribute("coverPreview", url);
            });
        }
        if (model.containsAttribute("coverPreview") || !submitted.isEmpty()) {
            model.addAttribute("publishedCoverReview", reviewed);
        }
        return Optional.empty();
    }

    public void failed(Form form, String principal, CatalogEditException error, Model model) {
        confirmation.discard(form.coverConfirmation(), principal);
        if (error.code() != STALE_EDIT) {
            return;
        }
        model.addAttribute("reloadRequired", true);
        if (form.coverReview() != null && !model.containsAttribute("coverCanceled")) {
            model.addAttribute("publishedCoverReview", form.coverReview().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey()).map(entry -> entry.getValue().text(entry.getKey())).toList());
        }
    }

    private boolean cancelCover(String action, String token, String editor, Model model) {
        if (!"cancel".equals(action)) {
            model.addAttribute("submittedCoverConfirmation", token);
            return false;
        }
        confirmation.discard(token, editor);
        model.addAttribute("coverCanceled", true);
        return true;
    }

    private Review reviewCover(Form form, String principal, Long id, Object formValues, String action,
                               Model model, HttpServletResponse response) {
        try {
            Review review = confirmation.review(form.cover(), form.crop(), form.coverConfirmation(), principal, id, form.revision(),
                    formValues, "preview".equals(action));
            if (!review.readyToSave()) {
                response.setHeader("Cache-Control", "private, no-store");
                model.addAttribute("coverConfirmation", review.token());
                model.addAttribute("coverPreview", review.previewUrl());
            }
            return review;
        } catch (ImageUpload.InvalidImage error) {
            model.addAttribute("coverError", "editor.blog.cover." + error.reason());
            return null;
        } catch (MediaUpload.ProcessingBusy error) {
            response.setStatus(503);
            response.setHeader("Retry-After", Integer.toString(error.retrySeconds()));
            model.addAttribute("coverError", "editor.blog.cover.busy");
            return null;
        }
    }

    public interface Form {
        MultipartFile cover();

        CoverCrop crop();

        String coverConfirmation();

        default UUID coverFormId() {
            return null;
        }

        default String revision() {
            return null;
        }

        default Map<TourLanguage, CoverLanguage> coverReview() {
            return null;
        }
    }

    public record CoverLanguage(
            @Size(max = 250, message = "{editor.blog.cover.altLength}") String altText,
            @Size(max = 500, message = "{editor.blog.cover.captionLength}") String caption,
            String acknowledged) {
        public CoverLanguage {
            altText = plainText(altText);
            caption = plainText(caption);
        }

        private static String plainText(String text) {
            return text == null ? "" : text.replace("\r\n", "\n").replace('\r', '\n');
        }

        CoverText text(TourLanguage language) {
            return new CoverText(language, altText, caption);
        }

        boolean isAcknowledged() {
            return "true".equals(acknowledged);
        }
    }
}
