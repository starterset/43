package am.mghon._43.questionnaire;

import am.mghon._43.catalog.Tag;
import am.mghon._43.catalog.TagCategory;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TourTemplateRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@Testcontainers
@SpringBootTest(properties = {"spring.flyway.locations=classpath:db/migration,classpath:db/slice5-upgrade",
        "inquiry.retention.cron=-", "inquiry.notifications.scheduled=false"})
@Transactional
class QuestionnaireSeedMigrationTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void shouldPreserveAssignedTagsAndSeedEveryInterestOptionWhenCodesCollide(
            @Autowired QuestionnaireService service, @Autowired TourTemplateRepository templates,
            @Autowired QuestionnaireScoringWeightRepository weights) {
        var assigned = templates.findById(101L).orElseThrow().tags();
        assertThat(assigned).extracting(Tag::id, Tag::code, Tag::category, tag -> tag.label(TourLanguage.EN))
                .containsExactlyInAnyOrder(
                        tuple(101L, "cultural-heritage", TagCategory.REGION, "Existing region"),
                        tuple(102L, "natural-landscapes", TagCategory.REGION, "Existing region"),
                        tuple(103L, "local-cuisine", TagCategory.REGION, "Existing region"),
                        tuple(104L, "cultural-heritage-1", TagCategory.REGION, "Existing region"),
                        tuple(105L, "standard-budget", TagCategory.BUDGET_BAND, "Existing budget"));
        var first = service.questions().getFirst();
        assertThat(first.options()).extracting(QuestionnaireOption::key)
                .containsExactly("cultural-heritage", "natural-landscapes", "local-cuisine");
        for (var option : first.options()) {
            assertThat(service.errors(first, new QuestionnaireForm(first.key(), List.of(option.key()), "", "")))
                    .isEmpty();
            assertThat(option.mappings()).singleElement().satisfies(mapping -> {
                assertThat(mapping.tagKey().category()).isEqualTo(TagCategory.INTEREST);
                assertThat(weights.findById(mapping.tagKey())).isPresent();
            });
        }
    }
}
