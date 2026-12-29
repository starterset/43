package am.mghon._43.media;

import org.jsoup.nodes.Document;

import static org.assertj.core.api.Assertions.assertThat;

public final class CoverControlAssertions {
    private CoverControlAssertions() {
    }

    public static void assertDecoupledAccessibleCoverControls(Document page, String cancelHref) {
        var coverControls = page.selectFirst("[data-cover-controls]");

        assertThat(coverControls).isNotNull();
        assertThat(coverControls.select("[data-cover-save]")).isEmpty();
        assertThat(coverControls.select("[style]")).isEmpty();
        assertThat(page.select(".staff-form-footer [data-cover-save]")).hasSize(1);
        assertThat(page.select(".staff-form-footer a.btn-secondary[href='" + cancelHref + "']")).hasSize(1);
        assertThat(page.select("form button[name=coverAction][value=preview]")).hasSize(1);
        assertThat(page.select("details[data-crop-coordinates]")).hasSize(1);
        assertThat(page.selectFirst("details[data-crop-coordinates]").hasAttr("open")).isFalse();
        assertThat(page.select("details[data-crop-coordinates] [data-crop-x], "
                + "details[data-crop-coordinates] [data-crop-y], details[data-crop-coordinates] [data-crop-width]"))
                .hasSize(3);
        var canvas = page.selectFirst("canvas[data-crop-frame][role=img][aria-live=polite]"
                + "[aria-describedby=cover-crop-readout]");
        assertThat(canvas).isNotNull();
        assertThat(canvas.hasClass("focus-visible:outline")).isFalse();
        assertThat(page.select("[data-crop-readout][aria-live=polite]")).hasSize(1);
        assertThat(page.select("form button:not([type=submit]):not([type=button])")).isEmpty();
        var coverInput = page.selectFirst("#cover");
        assertThat(coverInput).isNotNull();
        assertThat(coverInput.attr("aria-describedby")).isEqualTo("cover-help");
        assertThat(coverInput.hasAttr("aria-errormessage")).isFalse();
    }
}
