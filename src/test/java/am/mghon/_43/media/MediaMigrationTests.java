package am.mghon._43.media;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.*;
import am.mghon._43.questionnaire.QuestionnaireDefinition;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.persistence.EntityManager;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.awt.image.BufferedImage;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static am.mghon._43.catalog.TourLanguage.EN;
import static am.mghon._43.catalog.TourLanguage.RU;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@PostgresIntegrationTest
@SpringBootTest(properties = {"inquiry.retention.cron=-", "inquiry.notifications.scheduled=false"})
@AutoConfigureMockMvc
class MediaMigrationTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;
    @Autowired
    StaffAccountRepository accounts;
    @Autowired
    EntityManager em;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    MediaImageRepository images;
    @Autowired
    MediaVariantRepository variants;
    @Autowired
    MediaPayloadRepository payloads;
    @Autowired
    MediaService media;
    @Autowired
    MediaStorage storage;
    @Autowired
    MediaUpload uploads;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private long articleId(String path) {
        UUID publicId = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
        return em.createQuery("select article.id from BlogArticle article where article.publicId = :publicId", Long.class)
                .setParameter("publicId", publicId).getSingleResult();
    }

    @BeforeEach
    void createEditor() {
        if (accounts.findByLogin("editor").isEmpty()) {
            accounts.save(StaffAccountFixtures.editor());
        }
    }

    @Test
    void shouldPreserveTheSixStructuralRowsInTheFreshBaseline() {
        assertThat(em.createQuery("select tag.code from Tag tag", String.class).getResultList())
                .containsExactlyInAnyOrder("relaxed", "moderate", "active");
        assertThat(em.createQuery("select count(page) from SitePage page", Long.class).getSingleResult()).isEqualTo(2);
        var definition = em.find(QuestionnaireDefinition.class, QuestionnaireDefinition.SINGLETON_ID);
        assertThat(definition.available()).isFalse();
        assertThat(definition.revision()).isEqualTo(1);
        assertThat(em.createQuery("select count(definition) from QuestionnaireDefinition definition", Long.class)
                .getSingleResult()).isEqualTo(1);
    }

    @Test
    void shouldRejectMissingOwnersAndDuplicateCovers() throws Exception {
        long article = articleId(createArticle());
        var cover = uploads.prepareCover(MediaUploadTests.upload("jpeg", 1280, 720, BufferedImage.TYPE_INT_RGB));
        var tx = new TransactionTemplate(transactionManager);
        var ownerless = new MediaImage(article, cover, Instant.now());
        ownerless.blogArticleId = null;
        assertThatThrownBy(() -> images.saveAndFlush(ownerless)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(_ -> media.addCover(MediaService.CoverOwner.ARTICLE, Long.MAX_VALUE, cover)))
                .isInstanceOf(DataIntegrityViolationException.class);
        tx.executeWithoutResult(_ -> media.addCover(MediaService.CoverOwner.ARTICLE, article, cover));
        assertThatThrownBy(() -> tx.executeWithoutResult(_ -> media.addCover(MediaService.CoverOwner.ARTICLE, article, cover)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldShareIdenticalInlinePayloadsAndCascadeOwnedRowsOnArticleDeletion() throws Exception {
        String path = createArticle();
        long article = articleId(path);
        var inline = uploads.prepareInline(MediaUploadTests.upload("jpeg", 640, 360, BufferedImage.TYPE_INT_RGB));
        var tx = new TransactionTemplate(transactionManager);
        long imageId = tx.execute(_ -> {
            var body = new MediaImage(article, inline, Instant.now());
            body.role = MediaImage.Role.BODY;
            images.save(body);
            storage.store(body, inline);
            em.persist(new MediaLanguageEdition(body, EN, "A mountain", "Caption"));
            em.persist(new MediaLanguageEdition(body, RU, "Гора", null));
            return body.id;
        });
        var small = media.preview(imageId, MediaVariantKind.INLINE_SMALL).orElseThrow();
        var large = media.preview(imageId, MediaVariantKind.INLINE).orElseThrow();
        var savedImage = images.findById(imageId).orElseThrow();
        assertThat(small.publicUrl()).contains("/" + savedImage.publicId() + "/");
        assertThat(small.previewUrl()).contains("/" + savedImage.publicId() + "/");
        assertThat(savedImage.publicId()).isNotNull();
        assertThat(savedImage.publicId().version()).isEqualTo(4);
        assertThat(images.findByPublicId(savedImage.publicId())).isPresent()
                .get().extracting(img -> img.id).isEqualTo(imageId);
        assertThat(images.findByPublicIdAndRole(savedImage.publicId(), MediaImage.Role.BODY)).isPresent()
                .get().extracting(img -> img.id).isEqualTo(imageId);
        tx.executeWithoutResult(_ -> {
            var loaded = images.findByPublicId(savedImage.publicId()).orElseThrow();
            loaded.recordUpload(inline, Instant.now());
            images.saveAndFlush(loaded);
        });
        assertThat(images.findByPublicId(savedImage.publicId())).isPresent()
                .get().extracting(MediaImage::publicId).isEqualTo(savedImage.publicId());
        assertThat(small.payloadId()).isEqualTo(large.payloadId());
        assertThat(media.altText(imageId, EN)).isEqualTo("A mountain");
        assertThat(media.altText(imageId, RU)).isEqualTo("Гора");
        assertThatThrownBy(() -> tx.executeWithoutResult(_ ->
                em.persist(new MediaLanguageEdition(images.getReferenceById(imageId), EN, "Duplicate", null))))
                .isInstanceOf(RuntimeException.class).hasMessageContaining("media_translation_pkey");

        String translation = path + "/translations/EN";
        mvc.perform(post(translation).with(user("editor")).with(csrf()).param("revision", revision(translation))
                        .param("title", "Title").param("summary", "Summary").param("body", "Body"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(translation + "/publish").with(user("editor")).with(csrf())
                .param("revision", revision(translation))).andExpect(status().is3xxRedirection());
        mvc.perform(get(small.publicUrl())).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(small.previewUrl()).with(user("editor"))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"));
        mvc.perform(get("/media/" + imageId + "/" + MediaVariantKind.INLINE_SMALL.path() + "/"
                        + small.digest() + ".jpg"))
                .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/staff/editor/media/" + imageId + "/" + MediaVariantKind.INLINE_SMALL.path())
                        .with(user("editor")))
                .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control", "no-store"));

        String delete = path + "/delete";
        mvc.perform(post(delete).with(user("editor")).with(csrf()).param("revision", revision(delete)))
                .andExpect(status().is3xxRedirection());
        assertThat(images.existsById(imageId)).isFalse();
        assertThat(payloads.existsById(small.payloadId())).isFalse();
        assertThat(variants.findPreview(imageId, MediaVariantKind.INLINE)).isEmpty();
        assertThat(em.find(MediaLanguageEdition.class, new MediaLanguageEdition.Id(imageId, EN))).isNull();
    }

    @Test
    void shouldRequireAnAssignedPublishedTourForTourCoversAndCountryDerivatives() throws Exception {
        var cover = uploads.prepareCover(MediaUploadTests.upload("jpeg", 1280, 720, BufferedImage.TYPE_INT_RGB));
        var tx = new TransactionTemplate(transactionManager);
        var fixture = tx.execute(_ -> {
            var names = new DestinationNames("Name", "Name", "Name");
            var region = new Region("media-region", names, 0, null);
            em.persist(region);
            var country = new Country(region, "media-country", names, 0, null);
            em.persist(country);
            var tour = new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5));
            em.persist(tour);
            em.persist(new TourLanguageEdition(tour, EN, LanguageEditionStatus.PUBLISHED,
                    "Title", "Summary", "Audience", "Experience", "Itinerary"));
            var tourCover = new MediaImage(0, cover, Instant.now());
            tourCover.blogArticleId = null;
            tourCover.tourTemplateId = tour.id();
            images.save(tourCover);
            storage.store(tourCover, cover);
            var countryCover = new MediaImage(0, cover, Instant.now());
            countryCover.blogArticleId = null;
            countryCover.countryId = country.id();
            images.save(countryCover);
            storage.store(countryCover, cover);
            return new TourCoverFixture(tour.id(), country.id(), tourCover.id, countryCover.id);
        });
        assertThat(fixture).isNotNull();
        var tourCover = media.preview(fixture.tourCoverId(), MediaVariantKind.DETAIL).orElseThrow();
        var countryCover = media.preview(fixture.countryCoverId(), MediaVariantKind.DETAIL).orElseThrow();
        for (var variant : Set.of(tourCover, countryCover)) {
            mvc.perform(get(variant.publicUrl())).andExpect(status().isNotFound())
                    .andExpect(header().string("Cache-Control", "no-store"));
        }
        tx.executeWithoutResult(_ -> em.find(TourTemplate.class, fixture.tourId())
                .assignCountries(Set.of(em.find(Country.class, fixture.countryId()))));
        for (var variant : Set.of(tourCover, countryCover)) {
            var image = images.findById(variant.imageId()).orElseThrow();
            assertThat(variant.publicUrl()).contains("/" + image.publicId() + "/");
            mvc.perform(get(variant.publicUrl())).andExpect(status().isOk());
            mvc.perform(get("/media/" + variant.imageId() + "/" + variant.kind().path() + "/"
                            + variant.digest() + ".jpg"))
                    .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control", "no-store"));
        }
    }

    private String createArticle() throws Exception {
        return mvc.perform(post("/staff/editor/blog").with(user("editor")).with(csrf())
                        .param("articleDate", "2030-01-01"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    }

    private String revision(String path) throws Exception {
        var response = mvc.perform(get(path).with(user("editor"))).andExpect(status().isOk()).andReturn().getResponse();
        return requireNonNull(Jsoup.parse(response.getContentAsString()).selectFirst("input[name=revision]")).val();
    }

    private record TourCoverFixture(long tourId, long countryId, long tourCoverId, long countryCoverId) {
    }
}
