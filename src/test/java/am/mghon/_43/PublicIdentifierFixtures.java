package am.mghon._43;

import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Persists a complete graph of externally addressable records with known internal IDs
 * and distinct random UUIDv4 public IDs for external-identifier contract tests.
 */
public final class PublicIdentifierFixtures {
    private PublicIdentifierFixtures() {
    }

    public static Fixture seed(JdbcClient jdbc) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        UUID regionPublicId = UUID.randomUUID();
        long regionId = jdbc.sql("""
                INSERT INTO region (public_id, region_key, name_hy, name_en, name_ru, display_order)
                VALUES (:publicId, :key, 'Տարածաշրջան', 'Fixture Region', 'Регион', 10) RETURNING id
                """).param("publicId", regionPublicId).param("key", "fixture-region-" + suffix)
                .query(Long.class).single();

        UUID countryPublicId = UUID.randomUUID();
        long countryId = jdbc.sql("""
                INSERT INTO country (public_id, region_id, country_key, name_hy, name_en, name_ru, display_order)
                VALUES (:publicId, :regionId, :key, 'Երկիր', 'Fixture Country', 'Страна', 10) RETURNING id
                """).param("publicId", countryPublicId).param("regionId", regionId)
                .param("key", "fixture-country-" + suffix).query(Long.class).single();

        UUID subregionPublicId = UUID.randomUUID();
        long subregionId = jdbc.sql("""
                INSERT INTO subregion (public_id, country_id, subregion_key, name_hy, name_en, name_ru, display_order)
                VALUES (:publicId, :countryId, :key, 'Ենթատարածաշրջան', 'Fixture Subregion', 'Субрегион', 10) RETURNING id
                """).param("publicId", subregionPublicId).param("countryId", countryId)
                .param("key", "fixture-subregion-" + suffix).query(Long.class).single();

        UUID tagPublicId = UUID.randomUUID();
        String tagCode = "fixture-tag-" + suffix;
        long tagId = jdbc.sql("""
                INSERT INTO tag (public_id, code, category, label_hy, label_en, label_ru)
                VALUES (:publicId, :code, 'INTEREST', 'Պիտակ', 'Fixture Tag', 'Тег') RETURNING id
                """).param("publicId", tagPublicId).param("code", tagCode).query(Long.class).single();

        UUID tourPublicId = UUID.randomUUID();
        long tourId = jdbc.sql("""
                INSERT INTO tour_template (public_id, pace, featured)
                VALUES (:publicId, 'MODERATE', false) RETURNING id
                """).param("publicId", tourPublicId).query(Long.class).single();
        jdbc.sql("INSERT INTO tour_template_country (tour_template_id, country_id) VALUES (:tourId, :countryId)")
                .param("tourId", tourId).param("countryId", countryId).update();
        jdbc.sql("INSERT INTO tour_template_tag (tour_template_id, tag_id) VALUES (:tourId, :tagId)")
                .param("tourId", tourId).param("tagId", tagId).update();
        jdbc.sql("INSERT INTO tour_template_season (tour_template_id, month_number) VALUES (:tourId, 5)")
                .param("tourId", tourId).update();

        UUID ratePublicId = UUID.randomUUID();
        long rateId = jdbc.sql("""
                INSERT INTO seasonal_rate (public_id, tour_template_id, start_date, end_date, amount_amd)
                VALUES (:publicId, :tourId, :start, :end, 120000) RETURNING id
                """).param("publicId", ratePublicId).param("tourId", tourId)
                .param("start", LocalDate.of(2027, 5, 1)).param("end", LocalDate.of(2027, 5, 31))
                .query(Long.class).single();

        UUID optionPublicId = UUID.randomUUID();
        long optionId = jdbc.sql("""
                INSERT INTO tour_option (public_id, tour_template_id, option_key, kind, label_hy, label_en, label_ru, delta_amd)
                VALUES (:publicId, :tourId, 'fixture-extra', 'EXTRA', 'Հավելյալ', 'Fixture Extra', 'Доп. опция', 5000) RETURNING id
                """).param("publicId", optionPublicId).param("tourId", tourId).query(Long.class).single();

        UUID questionPublicId = UUID.randomUUID();
        long questionId = jdbc.sql("""
                INSERT INTO questionnaire_question (public_id, question_key, category, answer_type, display_order, active, required, prompt_hy, prompt_en, prompt_ru)
                VALUES (:publicId, :key, 'INTEREST', 'SINGLE_CHOICE', 100, true, true, 'Հարց', 'Fixture Question', 'Вопрос') RETURNING id
                """).param("publicId", questionPublicId).param("key", "fixture-question-" + suffix)
                .query(Long.class).single();

        UUID questionOptionPublicId = UUID.randomUUID();
        long questionOptionId = jdbc.sql("""
                INSERT INTO questionnaire_option (public_id, question_id, option_key, display_order, label_hy, label_en, label_ru, active)
                VALUES (:publicId, :questionId, 'fixture-opt', 1, 'Տարբերակ', 'Fixture Option', 'Вариант', true) RETURNING id
                """).param("publicId", questionOptionPublicId).param("questionId", questionId)
                .query(Long.class).single();

        UUID mappingPublicId = UUID.randomUUID();
        long mappingId = jdbc.sql("""
                INSERT INTO questionnaire_profile_mapping (public_id, option_id, category, tag_key, weight)
                VALUES (:publicId, :optionId, 'INTEREST', :tagCode, 1.0) RETURNING id
                """).param("publicId", mappingPublicId).param("optionId", questionOptionId)
                .param("tagCode", tagCode).query(Long.class).single();

        UUID servicePublicId = UUID.randomUUID();
        long serviceId = jdbc.sql("""
                INSERT INTO service_template (public_id, service_key, display_order)
                VALUES (:publicId, :key, 10) RETURNING id
                """).param("publicId", servicePublicId).param("key", "fixture-service-" + suffix)
                .query(Long.class).single();

        UUID articlePublicId = UUID.randomUUID();
        long articleId = jdbc.sql("""
                INSERT INTO blog_article (public_id, article_date)
                VALUES (:publicId, :date) RETURNING id
                """).param("publicId", articlePublicId).param("date", LocalDate.of(2027, 5, 1))
                .query(Long.class).single();

        UUID mediaPublicId = UUID.randomUUID();
        long mediaId = jdbc.sql("""
                INSERT INTO media_image (public_id, blog_article_id, role, display_order, upload_byte_count, source_sha256, created_at, modified_at)
                VALUES (:publicId, :articleId, 'BODY', 0, 256, :digest, now(), now()) RETURNING id
                """).param("publicId", mediaPublicId).param("articleId", articleId)
                .param("digest", "a".repeat(64)).query(Long.class).single();

        UUID inquiryPublicId = UUID.randomUUID();
        UUID inquirySubmissionUuid = UUID.randomUUID();
        long inquiryId = jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name)
                VALUES (:publicId, :submissionUuid, 'Fixture Traveler') RETURNING id
                """).param("publicId", inquiryPublicId).param("submissionUuid", inquirySubmissionUuid)
                .query(Long.class).single();

        return new Fixture(
                new Ref(regionId, regionPublicId),
                new Ref(countryId, countryPublicId),
                new Ref(subregionId, subregionPublicId),
                new Ref(tagId, tagPublicId),
                new Ref(tourId, tourPublicId),
                new Ref(rateId, ratePublicId),
                new Ref(optionId, optionPublicId),
                new Ref(questionId, questionPublicId),
                new Ref(questionOptionId, questionOptionPublicId),
                new Ref(mappingId, mappingPublicId),
                new Ref(serviceId, servicePublicId),
                new Ref(articleId, articlePublicId),
                new Ref(mediaId, mediaPublicId),
                new Ref(inquiryId, inquiryPublicId),
                inquirySubmissionUuid
        );
    }

    public record Ref(long id, UUID publicId) {
    }

    public record Fixture(
            Ref region,
            Ref country,
            Ref subregion,
            Ref tag,
            Ref tour,
            Ref seasonalRate,
            Ref tourOption,
            Ref question,
            Ref questionOption,
            Ref profileMapping,
            Ref service,
            Ref article,
            Ref mediaImage,
            Ref inquiry,
            UUID inquirySubmissionUuid
    ) {
        public List<UUID> allPublicIds() {
            return List.of(
                    region.publicId(), country.publicId(), subregion.publicId(), tag.publicId(),
                    tour.publicId(), seasonalRate.publicId(), tourOption.publicId(),
                    question.publicId(), questionOption.publicId(), profileMapping.publicId(),
                    service.publicId(), article.publicId(), mediaImage.publicId(), inquiry.publicId()
            );
        }

        public void cleanup(JdbcClient jdbc) {
            jdbc.sql("DELETE FROM inquiry WHERE id = :id").param("id", inquiry.id()).update();
            jdbc.sql("DELETE FROM blog_article WHERE id = :id").param("id", article.id()).update();
            jdbc.sql("DELETE FROM service_template WHERE id = :id").param("id", service.id()).update();
            jdbc.sql("DELETE FROM questionnaire_question WHERE id = :id").param("id", question.id()).update();
            jdbc.sql("DELETE FROM tour_template WHERE id = :id").param("id", tour.id()).update();
            jdbc.sql("DELETE FROM tag WHERE id = :id").param("id", tag.id()).update();
            jdbc.sql("DELETE FROM subregion WHERE id = :id").param("id", subregion.id()).update();
            jdbc.sql("DELETE FROM country WHERE id = :id").param("id", country.id()).update();
            jdbc.sql("DELETE FROM region WHERE id = :id").param("id", region.id()).update();
        }
    }
}
