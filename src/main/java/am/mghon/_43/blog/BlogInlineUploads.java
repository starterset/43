package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.media.InlineImageService;
import am.mghon._43.media.InlineImageService.BatchReview;
import am.mghon._43.media.MediaRetryList;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static am.mghon._43.catalog.CatalogEditException.Code.STALE_EDIT;
import static am.mghon._43.media.MediaService.CoverOwner.ARTICLE;

@Service
class BlogInlineUploads {
    private final BlogEditorService editor;
    private final InlineImageService images;
    private final MediaRetryList retries;

    BlogInlineUploads(BlogEditorService editor, InlineImageService images, MediaRetryList retries) {
        this.editor = editor;
        this.images = images;
        this.retries = retries;
    }

    private static boolean hasPendingResults(MediaRetryList.Pending pending, Submission upload) {
        return pending != null && upload.retryConfirmations().size() == pending.filenames().size();
    }

    private static void addPending(List<InlineImageService.UploadOutcome> outcomes, MediaRetryList.Pending pending,
                                   Submission upload, int offset) {
        for (int index = 0; index < pending.filenames().size(); index++) {
            int position = offset + index + 1;
            outcomes.add(InlineImageService.UploadOutcome.unprocessed(position, pending.filenames().get(index),
                    upload.retryConfirmations().get(index),
                    InlineImageService.confirmationPosition(upload.retryPositions(), index, position)));
        }
    }

    Result submit(long id, TourLanguage language, BlogEditorForms.LanguageEditionForm form, Submission upload,
                  HttpSession session, String editorName) {
        if ("cancel".equals(upload.action())) {
            if (upload.retryId() != null) {
                retries.cancel(session, editorName, ARTICLE, id, upload.retryId());
            }
            upload.confirmations().forEach(token -> images.discardPreview(token, editorName));
            upload.retryConfirmations().forEach(token -> images.discardPreview(token, editorName));
            return new Result(new BatchReview(List.of(), null), null, null, null, 0, null, false, true);
        }

        var startedAt = retries.now();
        if (!EditorRevision.matches(form.revision(), editor.languageEditionPreview(id, language).revision())) {
            throw new CatalogEditException(STALE_EDIT);
        }

        boolean retry = "retry".equals(upload.action());
        boolean confirm = "confirm".equals(upload.action());
        var pending = retries.current(session, editorName, ARTICLE, id)
                .filter(entry -> entry.retryId().equals(upload.retryId())).orElse(null);
        if ((retry || confirm && upload.retryId() != null) && pending == null) {
            return retained(id, session, upload, editorName, 0, "editor.blog.inline.retrySuperseded", true, true);
        }

        boolean continuing = confirm && hasPendingResults(pending, upload);
        if (continuing && pending.inProgress()) {
            return retained(id, session, upload, editorName, 0, "editor.blog.inline.retryInProgress", true, false);
        }

        MediaRetryList.Claim claim = null;
        if (retry) {
            var result = retries.claim(session, editorName, ARTICLE, id, upload.retryId());
            switch (result.status()) {
                case STALE -> {
                    return retained(id, session, upload, editorName, 0, "editor.blog.inline.retrySuperseded", true, true);
                }
                case TOO_EARLY -> {
                    return retained(id, session, upload, editorName, result.retryAfterSeconds(), null, false, false);
                }
                case IN_PROGRESS -> {
                    return retained(id, session, upload, editorName, 0, "editor.blog.inline.retryInProgress", true, false);
                }
                case CLAIMED -> claim = result.claim();
            }
        }

        try {
            if (retry && !pending.filenames().equals(InlineImageService.uploadFilenames(upload.files()))) {
                return retained(id, session, upload, editorName, 0, "editor.blog.inline.reselectRequired", true, true);
            }
            var tokens = retry ? upload.retryConfirmations() : upload.confirmations();
            if (confirm && (tokens.isEmpty() || tokens.size() != upload.files().size())) {
                return retained(id, session, upload, editorName, 0, "editor.blog.inline.reselectRequired", false, false);
            }

            var positions = retry ? upload.retryPositions() : upload.confirmationPositions();
            var previews = retry ? restorePreviews(upload, editorName) : new BatchReview(List.of(), null);
            int prefix = previews.outcomes().size();
            var review = images.reviewUploads(upload.files(), tokens, positions, editorName, id,
                    form.revision(), Arrays.asList(form.title(), form.summary(), form.body(),
                            form.inlineAltTexts(), form.inlineCaptions(), upload.alt(), upload.caption()),
                    !confirm && !retry, prefix);

            String revision = null;
            if (!review.approvedImages().isEmpty()) {
                revision = editor.addArticleBodyImages(id, language, form.revision(), review.approvedImages(),
                        upload.alt(), upload.caption());
                review = review.saved();
            } else if (review.retryAfterSeconds() > 0
                    && !EditorRevision.matches(form.revision(), editor.languageEditionPreview(id, language).revision())) {
                throw new CatalogEditException(STALE_EDIT);
            }

            String retryFilesId = null;
            boolean reset = false;
            int delay = review.retryAfterSeconds();
            if (delay > 0) {
                var filenames = new ArrayList<>(review.unprocessedFilenames());
                MediaRetryList.RecordResult update;
                if (retry) {
                    update = retries.recordRetryFailure(session, editorName, ARTICLE, id, claim,
                            filenames, delay, startedAt);
                } else if (continuing) {
                    filenames.addAll(pending.filenames());
                    update = retries.recordContinuationFailure(session, editorName, ARTICLE, id,
                            upload.retryId(), filenames, delay, startedAt);
                } else {
                    update = retries.recordFailure(session, editorName, ARTICLE, id, filenames, delay, startedAt);
                }
                reset = !update.recorded();
                if (!reset) {
                    retryFilesId = update.pending().retryId();
                }
            } else if (retry) {
                reset = !retries.complete(session, editorName, ARTICLE, id, claim);
            }

            var outcomes = new ArrayList<>(previews.outcomes());
            for (var outcome : review.outcomes()) {
                outcomes.add(outcome.atPosition(outcome.position() + prefix));
            }
            if (continuing && !reset) {
                addPending(outcomes, pending, upload, upload.files().size());
                if (retryFilesId == null) {
                    retryFilesId = pending.retryId();
                }
            }
            if (!"preview".equals(upload.action())) {
                outcomes.addAll(images.restoreErrors(upload.errors()));
            }
            return new Result(new BatchReview(outcomes, review.errorKey(), delay), revision, retryFilesId, prefix,
                    delay, delay > 0 ? "editor.blog.inline.busy" : null, false, reset);
        } finally {
            if (claim != null) {
                retries.release(session, editorName, ARTICLE, id, claim);
            }
        }
    }

    BatchReview restore(long id, HttpSession session, Submission upload, String editorName) {
        var outcomes = new ArrayList<>(restorePreviews(upload, editorName).outcomes());
        retries.current(session, editorName, ARTICLE, id)
                .filter(entry -> entry.retryId().equals(upload.retryId()) && hasPendingResults(entry, upload))
                .ifPresent(entry -> addPending(outcomes, entry, upload, outcomes.size()));
        outcomes.addAll(images.restoreErrors(upload.errors()));
        return new BatchReview(outcomes, null);
    }

    private BatchReview restorePreviews(Submission upload, String editorName) {
        return images.restoreUploads(upload.confirmations(), upload.filenames(), upload.confirmationPositions(),
                editorName);
    }

    private Result retained(long id, HttpSession session, Submission upload, String editorName, int delay,
                            String message, boolean conflict, boolean reset) {
        return new Result(restore(id, session, upload, editorName), null, null, null, delay, message, conflict, reset);
    }

    record Submission(List<MultipartFile> files, List<String> confirmations, List<String> filenames,
                      List<String> confirmationPositions, List<String> retryConfirmations,
                      List<String> retryPositions, List<String> errors, String retryId,
                      String action, String alt, String caption) {
        Submission {
            files = files == null ? List.of() : files;
            confirmations = confirmations == null ? List.of() : confirmations;
            filenames = filenames == null ? List.of() : filenames;
            confirmationPositions = confirmationPositions == null ? List.of() : confirmationPositions;
            retryConfirmations = retryConfirmations == null ? List.of() : retryConfirmations;
            retryPositions = retryPositions == null ? List.of() : retryPositions;
            errors = errors == null ? List.of() : errors;
        }
    }

    record Result(BatchReview review, String revision, String retryFilesId, Integer previewPrefix,
                  int retryAfter, String feedback, boolean conflict, boolean resetRetryFiles) {
    }
}
