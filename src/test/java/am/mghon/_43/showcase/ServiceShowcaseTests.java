package am.mghon._43.showcase;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.media.MediaService;
import am.mghon._43.media.MediaUpload;
import am.mghon._43.media.MediaVariantKind;
import jakarta.persistence.EntityManager;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.Cookie;
import org.hibernate.SessionFactory;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.UUID;
import java.util.regex.Pattern;

import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.LanguageEditionStatus.PUBLISHED;
import static am.mghon._43.catalog.LanguageEditionStatus.WITHDRAWN;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.notifications.scheduled=false",
        "spring.jpa.properties.hibernate.generate_statistics=true"
})
@AutoConfigureMockMvc
@PostgresIntegrationTest
@Transactional
class ServiceShowcaseTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;
    @Autowired
    EntityManager entityManager;
    @Autowired
    ServiceTemplateRepository templates;
    @Autowired
    ServiceLanguageEditionRepository translations;
    @Autowired
    MediaService media;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void shouldPreservePublicIdAcrossReloadAndDisplayOrderEdit() {
        var service = templates.saveAndFlush(new ServiceTemplate("uuid-service", 1));
        var publicId = service.publicId();
        assertThat(publicId).isNotNull();
        assertThat(publicId.version()).isEqualTo(4);
        entityManager.clear();

        var reloaded = templates.findByPublicId(publicId).orElseThrow();
        assertThat(reloaded.id()).isEqualTo(service.id());
        reloaded.changeDisplayOrder(2);
        templates.saveAndFlush(reloaded);
        entityManager.clear();

        var edited = templates.findByPublicId(publicId).orElseThrow();
        assertThat(edited.publicId()).isEqualTo(publicId);
        assertThat(edited.displayOrder()).isEqualTo(2);
    }

    @Test
    void shouldBrowsePublishedServicesByPublicUuidAndRetireNumericDetailUrls() throws Exception {
        var visa = templates.save(new ServiceTemplate("visa", 0));
        publish(visa, EN, "Visa assistance");
        entityManager.flush();

        var listing = Jsoup.parse(mvc.perform(get("/services").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(listing.select("a[href^=/services/]").eachAttr("href"))
                .containsExactly("/services/" + visa.publicId() + "?lang=en");
        mvc.perform(get("/services/{publicId}", visa.publicId()).param("lang", "en"))
                .andExpect(status().isOk());
        mvc.perform(get("/services/{id}", visa.id()).param("lang", "en"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRenderEmptyListsWithNoSeededServiceContent() throws Exception {
        assertThat(templates.count()).isZero();
        assertThat(translations.count()).isZero();

        for (String lang : new String[]{"hy", "en", "ru"}) {
            mvc.perform(get("/services").param("lang", lang))
                    .andExpect(status().isOk())
                    .andExpect(model().attribute("services", List.of()))
                    .andExpect(content().string(containsString(ResourceBundle
                            .getBundle("messages", lang.equals("hy") ? Locale.ROOT : Locale.forLanguageTag(lang))
                            .getString("services.empty"))));
            var preview = servicePreview(lang);
            assertThat(preview.select("article")).isEmpty();
            assertThat(preview.select("a").eachAttr("href")).containsExactly("/services?lang=" + lang);
            assertThat(preview.text()).contains(ResourceBundle
                    .getBundle("messages", lang.equals("hy") ? Locale.ROOT : Locale.forLanguageTag(lang))
                    .getString("services.empty"));
        }
    }

    @Test
    void shouldListPublishedCopyInTheActiveLanguageAndSortByDisplayOrderThenId() throws Exception {
        var visa = templates.save(new ServiceTemplate("visa-assistance", 20));
        var guided = templates.save(new ServiceTemplate("guided-tours", 10));
        var roadmap = templates.save(new ServiceTemplate("personalized-roadmaps", 10));
        publish(visa, HY, "Վիզայի աջակցություն");
        publish(visa, EN, "Visa assistance");
        publish(guided, EN, "Guided tours");
        publish(roadmap, EN, "Personalized roadmaps");
        publish(roadmap, RU, "Персональные маршруты");
        translations.save(new ServiceLanguageEdition(guided, HY, "Draft guided tours", null, null, null));
        entityManager.flush();
        entityManager.clear();

        mvc.perform(get("/services")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Վիզայի աջակցություն")))
                .andExpect(content().string(not(containsString("Draft guided tours"))))
                .andExpect(content().string(not(containsString("Visa assistance"))));
        var english = mvc.perform(get("/services").param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Guided tours summary")))
                .andExpect(content().string(not(containsString("Персональные маршруты"))))
                .andReturn().getResponse().getContentAsString();
        assertThat(english).containsSubsequence("Guided tours", "Personalized roadmaps", "Visa assistance");
        mvc.perform(get("/services").cookie(new Cookie("language", "ru"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Персональные маршруты")))
                .andExpect(content().string(not(containsString("Personalized roadmaps"))));
    }

    @Test
    void shouldLimitServicePreviewAfterFilteringAndReplaceWithdrawnCopyInIndexOrder() throws Exception {
        var draft = templates.save(new ServiceTemplate("draft", 0));
        translations.save(new ServiceLanguageEdition(draft, EN, "Draft service", null, null, null));
        publish(draft, RU, "Другая услуга");
        var last = templates.save(new ServiceTemplate("last", 30));
        var first = templates.save(new ServiceTemplate("first", 10));
        var second = templates.save(new ServiceTemplate("second", 10));
        var third = templates.save(new ServiceTemplate("third", 20));
        publish(last, EN, "Last service");
        var englishFirst = new ServiceLanguageEdition(first, EN, "First service", "<strong>Formatted summary</strong>",
                "Description", "Request");
        englishFirst.changeStatus(PUBLISHED);
        translations.save(englishFirst);
        publish(first, RU, "Первая услуга");
        publish(second, EN, "Second service");
        publish(third, EN, "Third service");

        var preview = servicePreview("en");
        assertThat(preview.select("article h3").eachText())
                .containsExactly("First service", "Second service", "Third service");
        assertThat(preview.select("article a").eachAttr("href")).containsExactly(
                "/services/" + first.publicId() + "?lang=en", "/services/" + second.publicId() + "?lang=en",
                "/services/" + third.publicId() + "?lang=en");
        assertThat(preview.select("article .rich-text strong").eachText()).containsExactly("Formatted summary");
        assertThat(preview.select("a[href='/services?lang=en']")).hasSize(1);

        englishFirst.changeStatus(WITHDRAWN);
        assertThat(servicePreview("en").select("article h3").eachText())
                .containsExactly("Second service", "Third service", "Last service");
        assertThat(servicePreview("ru").select("article h3").eachText())
                .containsExactly("Другая услуга", "Первая услуга");
    }

    private Element servicePreview(String language) throws Exception {
        var response = mvc.perform(get("/").param("lang", language)).andExpect(status().isOk())
                .andReturn().getResponse();
        var sections = Jsoup.parse(response.getContentAsString(StandardCharsets.UTF_8)).select("#services");
        assertThat(sections).hasSize(1);
        return sections.getFirst();
    }

    @Test
    void shouldFetchPublishedCardsAndNavigationInTwoQueriesWithAnEmptyPersistenceContext() throws Exception {
        var visa = templates.save(new ServiceTemplate("visa", 2));
        var guided = templates.save(new ServiceTemplate("guided", 1));
        publish(visa, EN, "Visa assistance");
        publish(guided, EN, "Guided tours");
        entityManager.flush();
        entityManager.clear();

        var statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        long before = statistics.getPrepareStatementCount();
        mvc.perform(get("/services").param("lang", "en")).andExpect(status().isOk())
                .andExpect(model().attribute("services", List.of(
                        new ServiceShowcaseService.ServiceCard(guided.publicId(), guided.id(),
                                "Guided tours", "Guided tours summary"),
                        new ServiceShowcaseService.ServiceCard(visa.publicId(), visa.id(),
                                "Visa assistance", "Visa assistance summary"))));
        assertThat(statistics.getPrepareStatementCount() - before).isEqualTo(2);
    }

    @Test
    void shouldReturnNotFoundForUnknownDraftWithdrawnAndMissingTranslations() throws Exception {
        var visa = templates.save(new ServiceTemplate("visa", 0));
        publish(visa, HY, "Visa");
        translations.save(new ServiceLanguageEdition(visa, EN, null, null, null, null));
        assertUnavailable(UUID.randomUUID(), "hy");
        assertUnavailable(visa.publicId(), "en");
        assertUnavailable(visa.publicId(), "ru");

        publish(visa, RU, "Виза").changeStatus(WITHDRAWN);
        assertUnavailable(visa.publicId(), "ru");
        mvc.perform(get("/services/{id}", visa.publicId())).andExpect(status().isOk());
    }

    @Test
    void shouldHideOnlyWithdrawnLanguagesAndKeepTheIdForRepublication() throws Exception {
        var visa = templates.save(new ServiceTemplate("visa", 0));
        var hy = publish(visa, HY, "Վիզա");
        var en = publish(visa, EN, "Visa");
        var ru = publish(visa, RU, "Виза");

        hy.changeStatus(WITHDRAWN);
        assertUnavailable(visa.publicId(), "hy");
        mvc.perform(get("/services")).andExpect(status().isOk())
                .andExpect(model().attribute("services", List.of()));
        mvc.perform(get("/services/{id}", visa.publicId()).param("lang", "en")).andExpect(status().isOk());

        mvc.perform(get("/services/{id}", visa.publicId()).param("lang", "ru")).andExpect(status().isOk());

        en.changeStatus(WITHDRAWN);
        ru.changeStatus(WITHDRAWN);
        for (String lang : new String[]{"hy", "en", "ru"}) {
            assertUnavailable(visa.publicId(), lang);
            mvc.perform(get("/services").param("lang", lang)).andExpect(status().isOk())
                    .andExpect(model().attribute("services", List.of()));
        }
        en.changeStatus(PUBLISHED);
        mvc.perform(get("/services/{id}", visa.publicId()).param("lang", "en")).andExpect(status().isOk());
    }

    @Test
    void shouldRenderEscapedParagraphsAndFormattedServiceCopy() throws Exception {
        var visa = templates.save(new ServiceTemplate("visa", 0));
        publish(visa, EN, "Visa").changeCopy("Visa", "<p><em>Visa summary</em></p>",
                "<p>&lt;b&gt;First&lt;/b&gt;</p><p>Second paragraph</p><script>hidden()</script>",
                "<blockquote>Prepare for your visit</blockquote>");
        mvc.perform(get("/services").param("lang", "en"))
                .andExpect(content().string(containsString("<em>Visa summary</em>")));

        mvc.perform(get("/services/{id}", visa.publicId()).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">&lt;b&gt;First&lt;/b&gt;</p>")))
                .andExpect(content().string(containsString(">Second paragraph</p>")))
                .andExpect(content().string(not(containsString("<b>First</b>"))))
                .andExpect(content().string(not(containsString("hidden()"))))
                .andExpect(content().string(containsString("<blockquote>Prepare for your visit</blockquote>")))
                .andExpect(content().string(containsString(
                        "/callback?serviceId=" + visa.publicId() + "&amp;lang=en\">Request a callback</a>")));
    }

    private static MediaUpload.PreparedImage coverImage(String sourceDigest) {
        byte[] bytes = inlineBytes();
        return new MediaUpload.PreparedImage(bytes.length, sourceDigest, false, List.of(
                new MediaUpload.Variant(MediaVariantKind.SMALL, 320, 180, 80, bytes),
                new MediaUpload.Variant(MediaVariantKind.CARD, 640, 360, 80, bytes),
                new MediaUpload.Variant(MediaVariantKind.DETAIL, 1280, 720, 80, bytes)), null);
    }

    private static MediaUpload.PreparedImage inlineImage(String sourceDigest) {
        byte[] bytes = inlineBytes();
        return new MediaUpload.PreparedImage(bytes.length, sourceDigest, false, List.of(
                new MediaUpload.Variant(MediaVariantKind.INLINE_SMALL, 640, 800, 80, bytes),
                new MediaUpload.Variant(MediaVariantKind.INLINE, 1280, 1600, 80, bytes)), null);
    }

    @Test
    void shouldOpenAnExplicitCoverBeforePublishedInlineImagesAndKeepDirectLinks() throws Exception {
        var visa = templates.save(new ServiceTemplate("visa", 0));
        var translation = publish(visa, EN, "Visa");
        publish(visa, HY, "Վիզայի աջակցություն");
        var russian = publish(visa, RU, "Виза");
        long imageId = media.addBodyImage(MediaService.CoverOwner.SERVICE, visa.id(), EN,
                inlineImage("c".repeat(64)), "Visa document checklist", "Keep documents together");
        long russianImageId = media.addBodyImage(MediaService.CoverOwner.SERVICE, visa.id(), RU,
                inlineImage("7".repeat(64)), "Список документов", "Соберите документы вместе");
        UUID imagePublicId = media.bodyImages(MediaService.CoverOwner.SERVICE, visa.id(), EN).getFirst().publicId();
        UUID russianImagePublicId = media.imagePublicId(russianImageId).orElseThrow();
        translation.changeCopy(translation.title(), translation.summary(),
                "<p>Prepare for the appointment.</p><p>[image:" + imagePublicId + "]</p>", translation.callToAction());
        russian.changeCopy(russian.title(), russian.summary(),
                "<p>Подготовьте документы.</p><p>[image:" + russianImagePublicId + "]</p>", russian.callToAction());
        media.addCover(MediaService.CoverOwner.SERVICE, visa.id(), coverImage("d".repeat(64)));

        var page = Jsoup.parse(mvc.perform(get("/services/{id}", visa.publicId()).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var links = page.select("main article a[data-gallery-image]");

        assertThat(links).hasSize(2);
        assertThat(links.get(0).attr("href")).contains("/detail/");
        assertThat(links.get(0).attr("href")).contains("/" + media.serviceCover(visa.id()).orElseThrow().publicId() + "/");
        assertThat(links.get(1).attr("href")).contains("/inline/");
        assertThat(links.get(1).attr("href")).contains("/" + imagePublicId + "/").startsWith("/media/");
        assertThat(requireNonNull(links.get(1).selectFirst("img")).attr("alt"))
                .isEqualTo("Visa document checklist");
        assertThat(requireNonNull(page.selectFirst("figure.rich-text-figure figcaption")).text())
                .isEqualTo("Keep documents together");
        assertThat(page.select("dialog[data-gallery-dialog]")).hasSize(1);
        assertThat(page.select("dialog [data-gallery-position].image-lightbox-position[aria-live=polite]")).hasSize(1);
        assertThat(requireNonNull(page.selectFirst("dialog [data-gallery-share]")).text()).isEqualTo("Share photo");
        assertThat(page.select("dialog [data-gallery-share-status][aria-live=polite]")).hasSize(1);
        assertThat(requireNonNull(page.selectFirst("dialog [data-gallery-share-status]"))
                .attr("data-share-success")).isEqualTo("Photo link shared.");
        assertThat(requireNonNull(page.selectFirst("dialog [data-gallery-share-status]"))
                .attr("data-copy-failure"))
                .isEqualTo("Could not copy the photo link. Select the link below to copy it manually.");
        var imageError = requireNonNull(page.selectFirst("dialog [data-gallery-image-error]"));
        assertThat(imageError.text()).isEqualTo("Could not load this image. Please try again.");
        assertThat(imageError.hasAttr("hidden")).isTrue();
        var retryButton = requireNonNull(page.selectFirst("dialog [data-gallery-retry]"));
        assertThat(retryButton.text()).isEqualTo("Retry");
        assertThat(retryButton.hasAttr("hidden")).isTrue();
        assertThat(page.select("dialog [data-gallery-share-fallback][hidden] input[readonly]")).hasSize(1);
        assertThat(page.select("script[src=/assets/inline-lightbox.js]")).hasSize(1);

        var russianPage = Jsoup.parse(mvc.perform(get("/services/{id}", visa.publicId()).param("lang", "ru"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var russianFigure = russianPage.select("figure.rich-text-figure").last();
        assertThat(russianFigure).isNotNull();
        assertThat(requireNonNull(russianFigure.selectFirst("img")).attr("alt")).isEqualTo("Список документов");
        assertThat(requireNonNull(russianFigure.selectFirst("figcaption")).text())
                .isEqualTo("Соберите документы вместе");
        assertThat(requireNonNull(russianPage.selectFirst("dialog[data-gallery-dialog]"))
                .attr("data-gallery-position-format")).isEqualTo("Изображение {0} из {1}");
        assertThat(requireNonNull(russianPage.selectFirst("dialog [data-gallery-share]")).text())
                .isEqualTo("Поделиться фотографией");
        assertThat(requireNonNull(russianPage.selectFirst("dialog [data-gallery-share-status]"))
                .attr("data-copy-success")).isEqualTo("Ссылка на фотографию скопирована в буфер обмена.");
        assertThat(requireNonNull(russianPage.selectFirst("dialog [data-gallery-image-error]")).text())
                .isEqualTo("Не удалось загрузить изображение. Попробуйте ещё раз.");
        assertThat(requireNonNull(russianPage.selectFirst("dialog [data-gallery-retry]")).text())
                .isEqualTo("Повторить");

        var armenianPage = Jsoup.parse(mvc.perform(get("/services/{id}", visa.publicId()).param("lang", "hy"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(requireNonNull(armenianPage.selectFirst("dialog [data-gallery-share]")).text())
                .isEqualTo("Կիսվել լուսանկարով");
        assertThat(requireNonNull(armenianPage.selectFirst("dialog [data-gallery-share-status]"))
                .attr("data-share-failure")).isEqualTo("Չհաջողվեց կիսվել լուսանկարի հղմամբ։");
        assertThat(requireNonNull(armenianPage.selectFirst("dialog [data-gallery-image-error]")).text())
                .isEqualTo("Չհաջողվեց բեռնել պատկերը։ Խնդրում ենք կրկին փորձել։");
        assertThat(requireNonNull(armenianPage.selectFirst("dialog [data-gallery-retry]")).text())
                .isEqualTo("Կրկին փորձել");
    }

    @Test
    void shouldCarryServiceAndExplicitFormLanguageAcrossCallbackValidation() throws Exception {
        var visa = templates.save(new ServiceTemplate("visa", 0));
        publish(visa, EN, "Visa assistance");
        publish(visa, RU, "Помощь с визой");
        String id = visa.publicId().toString();
        mvc.perform(get("/services/{id}", id).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Visa assistance description")))
                .andExpect(content().string(containsString("Request Visa assistance")))
                .andExpect(content().string(containsString("/callback?serviceId=" + id + "&amp;lang=en")));

        var detail = mvc.perform(get("/services/{id}", id).param("lang", "ru"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var callbackLink = Pattern.compile("href=\"(/callback\\?serviceId=" + id + "&amp;lang=ru)\"")
                .matcher(detail);
        assertThat(Jsoup.parse(detail).select("header .site-primary-links a[href='/?lang=ru#services']"))
                .hasSize(1);
        assertThat(callbackLink.find()).isTrue();

        var page = mvc.perform(get(URI.create(callbackLink.group(1).replace("&amp;", "&"))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Помощь с визой")))
                .andExpect(content().string(containsString("formaction=\"/callback?lang=en\"")))
                .andExpect(content().string(containsString("name=\"serviceId\" value=\"" + id + "\"")))
                .andExpect(content().string(containsString("name=\"lang\" value=\"ru\"")))
                .andReturn().getResponse().getContentAsString();
        var switcher = Pattern.compile("<nav [^>]*id=\"language-switch\"[^>]*>(.*?)</nav>", Pattern.DOTALL)
                .matcher(page);
        assertThat(switcher.find()).isTrue();
        String languageLinks = switcher.group(1);
        assertThat(Pattern.compile("<button(?=[^>]*aria-current=\"true\")(?=[^>]*lang=\"ru\")"
                        + "(?=[^>]*form=\"inquiry-form\")"
                        + "(?=[^>]*formaction=\"/callback\\?lang=ru\")"
                        + "(?=[^>]*name=\"switchLanguage\")(?=[^>]*value=\"ru\")[^>]*>")
                .matcher(languageLinks).find()).isTrue();
        assertThat(Pattern.compile("aria-current=\"").matcher(languageLinks).results().count()).isOne();
        for (String language : List.of("hy", "en")) {
            assertThat(languageLinks).contains("formaction=\"/callback?lang=" + language + "\"");
            assertThat(languageLinks).contains("value=\"" + language + "\"");
        }

        var key = Pattern.compile("name=\"submissionKey\" value=\"([^\"]+)\"").matcher(page);
        assertThat(key.find()).isTrue();

        mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", "en"))
                        .param("serviceId", id).param("lang", "ru")
                        .param("submissionKey", key.group(1)).param("partySize", "many"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Помощь с визой")))
                .andExpect(content().string(containsString("name=\"submissionKey\" value=\"" + key.group(1) + "\"")))
                .andExpect(content().string(containsString("name=\"serviceId\" value=\"" + id + "\"")))
                .andExpect(content().string(containsString("name=\"lang\" value=\"ru\"")));
    }

    @Test
    void shouldRejectDuplicateTranslationForTheSameServiceAndLanguage() {
        var visa = templates.save(new ServiceTemplate("visa", 0));
        publish(visa, HY, "Visa");
        assertThatThrownBy(() -> translations.saveAndFlush(
                new ServiceLanguageEdition(visa, HY, null, null, null, null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldRejectWhitespaceOnlyPublishedCopy() {
        var visa = templates.save(new ServiceTemplate("visa", 0));
        var translation = new ServiceLanguageEdition(visa, HY, "Visa", "Summary", "Description", "\t\n");
        translation.changeStatus(PUBLISHED);
        assertThatThrownBy(() -> translations.saveAndFlush(translation))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private ServiceLanguageEdition publish(ServiceTemplate template, TourLanguage language, String title) {
        var translation = new ServiceLanguageEdition(template, language, title, title + " summary",
                title + " description", "Request " + title);
        translation.changeStatus(PUBLISHED);
        return translations.save(translation);
    }

    @Test
    void shouldRenderOnlyReferencedPublishedServiceImagesAndServeTheirPublicVariants() throws Exception {
        var visa = templates.save(new ServiceTemplate("visa", 0));
        var translation = publish(visa, EN, "Visa");
        long imageId = media.addBodyImage(MediaService.CoverOwner.SERVICE, visa.id(), EN, inlineImage("a".repeat(64)),
                "Visa document checklist", "Keep documents together");
        long unreferencedImageId = media.addBodyImage(MediaService.CoverOwner.SERVICE, visa.id(), EN, inlineImage("b".repeat(64)),
                "Unreferenced photograph", null);
        UUID imagePublicId = media.bodyImages(MediaService.CoverOwner.SERVICE, visa.id(), EN).getFirst().publicId();
        translation.changeCopy(translation.title(), translation.summary(),
                "<p>Prepare for the appointment.</p><p>[image:" + imagePublicId + "]</p>", translation.callToAction());

        String html = mvc.perform(get("/services/{id}", visa.publicId()).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var document = Jsoup.parse(html);
        var figure = document.selectFirst("figure.rich-text-figure");
        assertThat(figure).isNotNull();
        assertThat(figure.selectFirst("img").attr("alt")).isEqualTo("Visa document checklist");
        assertThat(figure.selectFirst("figcaption").text()).isEqualTo("Keep documents together");
        assertThat(document.text()).doesNotContain("[image:");

        var referencedVariant = media.bodyImages(MediaService.CoverOwner.SERVICE, visa.id(), EN).getFirst()
                .variants().getFirst();
        mvc.perform(get(referencedVariant.publicUrl())).andExpect(status().isOk())
                .andExpect(content().bytes(inlineBytes()));
        var unreferencedVariant = media.bodyImage(MediaService.CoverOwner.SERVICE, visa.id(), unreferencedImageId, EN)
                .orElseThrow().variants().getFirst();
        mvc.perform(get(unreferencedVariant.publicUrl())).andExpect(status().isNotFound());
    }

    private static byte[] inlineBytes() {
        return new byte[]{1, 2, 3, 4};
    }

    private void assertUnavailable(UUID publicId, String lang) throws Exception {
        var response = mvc.perform(get("/services/{id}", publicId).param("lang", lang))
                .andExpect(status().isNotFound())
                .andExpect(cookie().value("language", lang))
                .andReturn().getResponse();
        var error = mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)
                        .cookie(response.getCookie("language")).accept("text/html"))
                .andExpect(status().isNotFound()).andReturn().getResponse();
        String title = ResourceBundle.getBundle("messages", lang.equals("hy") ? Locale.ROOT : Locale.forLanguageTag(lang))
                .getString("error.404.title");
        assertThat(error.getContentAsString(StandardCharsets.UTF_8))
                .contains("<html lang=\"" + lang + "\">", "<title>" + title + "</title>");
        mvc.perform(get("/callback").param("serviceId", publicId.toString()).param("lang", lang))
                .andExpect(status().isNotFound());
    }
}
