package am.mghon._43.catalog;

import am.mghon._43.blog.BlogEditorFixtures;
import am.mghon._43.blog.BlogEditorService;
import am.mghon._43.blog.BlogService;
import am.mghon._43.foundation.LanguageEditionSummary;
import am.mghon._43.inquiry.InquiryDetailsRepository;
import am.mghon._43.inquiry.InquiryRepository;
import am.mghon._43.inquiry.InquiryWorkflowRepository;
import am.mghon._43.inquiry.LeadNotificationRepository;
import am.mghon._43.media.CoverResolver;
import am.mghon._43.media.MediaService.CoverChange;
import am.mghon._43.media.MediaService.CoverState;
import am.mghon._43.media.MockMedia;
import am.mghon._43.pages.SitePageEditorService;
import am.mghon._43.pages.SitePageService;
import am.mghon._43.questionnaire.QuestionnaireDefinitionRepository;
import am.mghon._43.questionnaire.QuestionnaireJourneyRepository;
import am.mghon._43.questionnaire.QuestionnaireQuestionRepository;
import am.mghon._43.questionnaire.QuestionnaireScoringWeightRepository;
import am.mghon._43.showcase.ServiceEditorService;
import am.mghon._43.showcase.ServiceShowcaseService;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.MessageSource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.SeasonalRateEditorService.RateValues;
import static am.mghon._43.catalog.TagEditorService.TagLabels;
import static am.mghon._43.catalog.TourEditorService.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false"
})
@AutoConfigureMockMvc
@MockMedia
class CatalogEditorControllerTests {
    private static final String TAGS = "/staff/editor/tags";
    private static final String TOURS = "/staff/editor/tours";
    private static final UUID TOUR_PUBLIC_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID TAG_PUBLIC_ID = UUID.fromString("00000000-0000-0000-0000-000000000007");
    private static final UUID RATE_PUBLIC_ID = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID OPTION_PUBLIC_ID = UUID.fromString("00000000-0000-0000-0000-000000000012");
    private static final UUID PACE_TAG_PUBLIC_ID = UUID.fromString("00000000-0000-0000-0000-000000000008");
    private static final String TOUR_PATH = TOURS + "/" + TOUR_PUBLIC_ID;
    private static final String TAG_PATH = TAGS + "/" + TAG_PUBLIC_ID;
    private static final String TRANSLATION = TOUR_PATH + "/editions/EN";
    private static final String RATES = TOUR_PATH + "/rates";
    private static final String OPTIONS = TOUR_PATH + "/options";
    private static final String RATE_PATH = RATES + "/" + RATE_PUBLIC_ID;
    private static final String OPTION_PATH = OPTIONS + "/" + OPTION_PUBLIC_ID;
    private static final TourOption.Values EXTRA = new TourOption.Values(TourOption.Kind.EXTRA, null,
            "Լճի էքսկուրսիա", "Lake excursion", "Экскурсия к озеру", 7002L);
    private static final String TEMPLATE_REVISION = "b".repeat(64);
    private static final CoverChange NO_COVER_CHANGE = new CoverChange(null, List.of(), false, false);
    private static final TemplateValues TEMPLATE =
            new TemplateValues(new TemplateDetails(TourPace.RELAXED, Set.of(5)), Set.of(TAG_PUBLIC_ID));

    @Autowired
    MockMvc mvc;
    @Autowired
    MessageSource messages;
    @MockitoBean
    private BlogService blog;
    @MockitoBean
    private BlogEditorService blogEditor;
    @MockitoBean
    private SitePageService sitePages;
    @MockitoBean
    private SitePageEditorService sitePageEditor;
    @MockitoBean
    private ServiceShowcaseService showcase;
    @MockitoBean
    private ServiceEditorService serviceEditor;

    @MockitoBean
    StaffAccountRepository staffAccounts;
    @MockitoBean
    CoverResolver covers;
    @MockitoBean
    InquiryRepository inquiries;
    @MockitoBean
    InquiryDetailsRepository inquiryDetails;
    @MockitoBean
    InquiryWorkflowRepository inquiryWorkflows;
    @MockitoBean
    LeadNotificationRepository notifications;
    @MockitoBean
    TagRepository tagRepository;
    @MockitoBean
    TourTemplateRepository templateRepository;
    @MockitoBean
    TourLanguageEditionRepository translationRepository;
    @MockitoBean
    RegionRepository regions;
    @MockitoBean
    CountryRepository countries;
    @MockitoBean
    SubregionRepository subregions;
    @MockitoBean
    QuestionnaireScoringWeightRepository scoringWeights;
    @MockitoBean
    QuestionnaireJourneyRepository journeys;
    @MockitoBean
    QuestionnaireQuestionRepository questions;
    @MockitoBean
    QuestionnaireDefinitionRepository questionnaireDefinitions;
    @MockitoBean
    SeasonalRateRepository rateRepository;
    @MockitoBean
    CatalogEditorQueries queries;
    @MockitoBean
    TagEditorService tags;
    @MockitoBean
    TourEditorService tours;
    @MockitoBean
    SeasonalRateEditorService rates;
    @MockitoBean
    TourOptionEditorService options;
    @MockitoBean
    TourOptionRepository optionRepository;

    private static Stream<Arguments> editorGetRequests() {
        return withEachAccount(Stream.of(TAGS, TAGS + "/new", TAG_PATH, TAG_PATH + "/delete", TOURS, TOURS + "/new",
                TOUR_PATH, TRANSLATION, RATES, RATE_PATH, OPTIONS, OPTION_PATH));
    }

    private static Stream<Arguments> editorPostRequests() {
        return withEachAccount(Stream.of(TAGS + "/new", TAG_PATH, TOURS + "/new", TOUR_PATH,
                TRANSLATION, TRANSLATION + "/publish", TRANSLATION + "/withdraw", RATES,
                RATE_PATH, RATE_PATH + "/remove", OPTIONS, OPTION_PATH, OPTION_PATH + "/remove"));
    }

    private static Stream<Arguments> withEachAccount(Stream<String> paths) {
        return paths.flatMap(path -> Stream.of(EditorAccess.values()).map(account -> Arguments.of(path, account)));
    }

    private static MockHttpServletRequestBuilder submit(String path) {
        return post(path).with(user("editor")).with(csrf()).cookie(new Cookie("language", "en"));
    }

    private static MockHttpServletRequestBuilder rateSubmit(String path, String amount) {
        return submit(path).param("startDate", "2027-05-01").param("endDate", "2027-05-31")
                .param("amountAmd", amount);
    }

    private static MockHttpServletRequestBuilder optionSubmit(String path, String delta) {
        return submit(path).param("kind", EXTRA.kind().name())
                .param("hy", EXTRA.hy()).param("en", EXTRA.en()).param("ru", EXTRA.ru()).param("deltaAmd", delta);
    }

    private static SharedPreview sharedPreview(TemplateValues values) {
        return new SharedPreview(values, TEMPLATE_REVISION, new CoverState(Optional.empty(), List.of(), Optional.empty()));
    }

    @BeforeEach
    void setUp() {
        when(covers.resolve(anyList())).thenReturn(Map.of());
        when(sitePageEditor.fixedPageSavedLanguages()).thenReturn(Map.of("about", Set.of(), "contacts", Set.of()));
        var tag = new Tag("walk", TagCategory.INTEREST, "Քայլք", "Walking", "Прогулки");
        ReflectionTestUtils.setField(tag, "id", 7L);
        ReflectionTestUtils.setField(tag, "publicId", TAG_PUBLIC_ID);
        when(queries.tags()).thenReturn(List.of(tag));
        when(queries.tagGroups()).thenReturn(List.of(new CatalogEditorQueries.TagGroup("INTEREST", List.of(tag))));
        when(queries.tag(TAG_PUBLIC_ID)).thenReturn(tag);
        when(queries.tagPublicId(7)).thenReturn(TAG_PUBLIC_ID);
        when(tags.deletePreview(eq(7L), any())).thenReturn(new TagEditorService.TagDeletePreview(
                7L, "walk", "Walking", false, "a".repeat(64), List.of()));
        when(queries.templates(TourLanguage.HY)).thenReturn(List.of(new CatalogEditorQueries.TemplateRow(
                TOUR_PUBLIC_ID, "Քայլարշավ")));
        var emptyEditions = Arrays.stream(TourLanguage.values())
                .map(language -> new LanguageEditionSummary(language, null, null)).toList();
        when(queries.languageEditionSummaries(anyLong())).thenReturn(emptyEditions);
        when(queries.templateId(TOUR_PUBLIC_ID)).thenReturn(3L);
        when(queries.templatePublicId(3)).thenReturn(TOUR_PUBLIC_ID);
        when(queries.templateTitle(eq(3L), any())).thenReturn("Valley walk");
        when(tours.sharedPreview(3)).thenReturn(sharedPreview(TEMPLATE));
        var rate = new SeasonalRate(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5)),
                LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 31), 1500L);
        ReflectionTestUtils.setField(rate, "id", 11L);
        ReflectionTestUtils.setField(rate, "publicId", RATE_PUBLIC_ID);
        when(queries.rates(3)).thenReturn(List.of(rate));
        when(queries.rate(3, RATE_PUBLIC_ID)).thenReturn(Optional.of(rate));
        var option = new TourOption(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5)), "lake-excursion", EXTRA);
        ReflectionTestUtils.setField(option, "id", 12L);
        ReflectionTestUtils.setField(option, "publicId", OPTION_PUBLIC_ID);
        when(options.list(3)).thenReturn(List.of(option));
        when(options.find(3, OPTION_PUBLIC_ID)).thenReturn(Optional.of(option));
        when(staffAccounts.findByLogin("editor")).thenReturn(Optional.of(StaffAccountFixtures.editor()));
        when(staffAccounts.findByLogin("agent")).thenReturn(Optional.of(StaffAccountFixtures.agent()));
        when(staffAccounts.findByLogin("both")).thenReturn(Optional.of(StaffAccountFixtures.editorAndAgent()));
        when(staffAccounts.findByLogin("disabled")).thenReturn(Optional.of(StaffAccountFixtures.disabledEditor()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"hy", "en", "ru"})
    void shouldRenderEditorScreensWithoutMissingMessages(String language) throws Exception {
        String root = "/staff/editor";
        UUID blogPublicId = BlogEditorFixtures.stubMissingTranslation(blogEditor, 3L, TourLanguage.EN);
        when(templateRepository.findById(3L)).thenReturn(Optional.of(
                new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5))));
        for (String path : List.of(TAGS, TAGS + "/new", TAG_PATH, TOURS, TOURS + "/new", TOUR_PATH,
                TRANSLATION, RATES, RATE_PATH, OPTIONS, OPTION_PATH, TOUR_PATH + "/countries",
                root + "/services", root + "/services/new",
                root + "/blog", root + "/blog/new", root + "/blog/" + blogPublicId + "/article/EN",
                root + "/pages",
                root + "/destinations", root + "/destinations/new",
                root + "/questionnaire", root + "/questionnaire/questions/new")) {
            mvc.perform(get(path).with(user("both")).cookie(new Cookie("language", language)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("<html lang=\"" + language + "\"")))
                    .andExpect(content().string(not(containsString("??"))));
        }
        mvc.perform(post(root + "/pages/contacts").with(user("editor")).with(csrf())
                        .cookie(new Cookie("language", language)).param("email", "invalid"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"invalid\"")))
                .andExpect(content().string(not(containsString("??"))));
    }

    @Test
    void shouldRenderTourWorkbenchWithLocalizedEditionRailAndRelatedResources() throws Exception {
        var editions = List.of(
                new LanguageEditionSummary(TourLanguage.HY, LanguageEditionStatus.DRAFT, "Հայերեն վերնագիր"),
                new LanguageEditionSummary(TourLanguage.EN, LanguageEditionStatus.PUBLISHED, "Valley walk"),
                new LanguageEditionSummary(TourLanguage.RU, null, null));
        when(tours.sharedPreview(3)).thenReturn(new SharedPreview(TEMPLATE, TEMPLATE_REVISION,
                new CoverState(Optional.empty(), List.of(), Optional.empty()), editions));
        when(queries.creatorLogin(3)).thenReturn("vahe");
        when(queries.assignedCountryCount(3)).thenReturn(2);

        var document = Jsoup.parse(mvc.perform(get(TOUR_PATH).with(user("editor"))
                        .cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        verify(queries, never()).languageEdition(anyLong(), any());
        assertThat(document.select(".staff-workbench-layout.has-rail")).hasSize(1);
        assertThat(document.select(".staff-breadcrumbs li[aria-current=page]").text()).isEqualTo("Valley walk");
        assertThat(document.select(".staff-page-header h1").text()).isEqualTo("Valley walk");
        assertThat(document.select(".staff-page-description").text()).isNotBlank();
        assertThat(document.select(".staff-form-footer")).hasSize(1);
        assertThat(document.select(".staff-form-footer a.btn-secondary[href='" + TOURS + "']")).hasSize(1);
        assertThat(document.select(".staff-language-rail[aria-label='Language editions']")).hasSize(1);
        assertThat(document.select(".staff-language-row")).hasSize(3);
        assertThat(document.select(".staff-language-row[data-language=HY] [data-status=DRAFT]")).hasSize(1);
        assertThat(document.select(".staff-language-row[data-language=EN] [data-status=PUBLISHED]")).hasSize(1);
        assertThat(document.select(".staff-language-row[data-language=RU] [data-status=NEW]")).hasSize(1);
        assertThat(document.select(".staff-language-row[data-language=HY] .staff-language-title").text())
                .isEqualTo("Հայերեն վերնագիր");
        assertThat(document.select(".staff-sub-resource-card")).hasSize(3);
        assertThat(document.select(".staff-sub-resource-card").get(0).text())
                .contains("Seasonal rates", "Manage seasonal rates", "1");
        assertThat(document.select(".staff-sub-resource-card").get(1).text())
                .contains("Itinerary options", "Manage itinerary options", "1");
        assertThat(document.select(".staff-sub-resource-card").get(2).text())
                .contains("Countries", "Assign countries", "2");
        assertThat(document.select(".staff-record-danger-card .staff-record-creator").text()).contains("vahe");
        assertThat(document.select(".staff-record-danger-card .btn-danger-outline")).hasSize(1);
    }

    @Test
    void shouldRenderTourEditionWorkbenchWithLocalizedTitleAndStatuses() throws Exception {
        var editions = List.of(
                new LanguageEditionSummary(TourLanguage.HY, LanguageEditionStatus.DRAFT, "Հայերեն վերնագիր"),
                new LanguageEditionSummary(TourLanguage.EN, LanguageEditionStatus.PUBLISHED, "Valley walk"),
                new LanguageEditionSummary(TourLanguage.RU, null, null));
        var copy = new LanguageEditionCopy("Valley walk", "A walk through a mountain valley", "Families",
                "A lake picnic", "A two-day hiking trail");
        when(queries.languageEdition(3, TourLanguage.EN))
                .thenReturn(Optional.of(new LanguageEditionValues(LanguageEditionStatus.PUBLISHED, copy)));
        when(queries.languageEditionSummaries(3)).thenReturn(editions);

        var page = Jsoup.parse(mvc.perform(get(TRANSLATION).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(page.select("h1").text()).isEqualTo("Valley walk — English");
        assertThat(page.select("title").text()).isEqualTo("Valley walk — English");
        assertThat(page.select(".staff-breadcrumbs li[aria-current=page]").text()).isEqualTo("English");
        assertThat(page.select(".staff-edition-tabs li").eachAttr("data-language"))
                .containsExactly("HY", "EN", "RU");
        assertThat(page.select(".staff-edition-tab[aria-current=page]").attr("data-language")).isEqualTo("EN");
        assertThat(page.select(".staff-edition-tab[data-language=HY] [data-status=DRAFT]")).hasSize(1);
        assertThat(page.select(".staff-edition-tab[data-language=EN] [data-status=PUBLISHED]")).hasSize(1);
        assertThat(page.select(".staff-edition-tab[data-language=RU] [data-status=NEW]")).hasSize(1);
        assertThat(page.select(".staff-language-switch-live-effect")).hasSize(1);
        assertThat(page.select(".staff-edition-action-bar .btn-primary[data-edition-action=save]")).hasSize(1);
        assertThat(page.select(".staff-edition-action-bar .staff-edition-action-notice")).hasSize(1);
        assertThat(page.select(".staff-publication-readiness .staff-readiness-ready")).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(LanguageEditionStatus.class)
    void shouldPrefillANewTourEditionFromASavedSiblingAndRenderAReadOnlyReference(
            LanguageEditionStatus sourceStatus) throws Exception {
        String imageMarker = "[image:00000000-0000-0000-0000-000000000099]";
        var sourceCopy = new LanguageEditionCopy("Հայկական ուղի", "Ամփոփում", "Ընտանիքներ",
                "<p>Հատուկ փորձառություն " + imageMarker + "</p>",
                "<p>Օր առաջին</p><p>[[hike|Լեռնային քայլք]]</p>");
        var source = new LanguageEditionValues(sourceStatus, sourceCopy);
        when(queries.languageEdition(3, TourLanguage.HY)).thenReturn(Optional.of(source));
        when(queries.languageEdition(3, TourLanguage.EN)).thenReturn(Optional.empty());
        when(queries.languageEditionSummaries(3)).thenReturn(List.of(
                new LanguageEditionSummary(TourLanguage.HY, sourceStatus, sourceCopy.title()),
                new LanguageEditionSummary(TourLanguage.EN, null, null),
                new LanguageEditionSummary(TourLanguage.RU, null, null)));

        var page = Jsoup.parse(mvc.perform(get(TRANSLATION).with(user("editor")).param("lang", "en")
                        .param("copyFromLanguage", "HY"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(page.select("#title").val()).isEqualTo(sourceCopy.title());
        assertThat(page.select("#signatureExperience").text()).contains(imageMarker);
        assertThat(page.select("#itinerary").text()).contains("[[hike|Լեռնային քայլք]]");
        assertThat(page.select("[data-edition-copy-form] option").eachText())
                .anySatisfy(text -> assertThat(text).contains("Armenian",
                        messages.getMessage("editor.status." + sourceStatus.name(), null, Locale.ENGLISH)));
        verify(tours, never()).saveLanguageEdition(anyLong(), any(), anyString(), any(), anyMap(), anyMap(), any(), anyMap());

        String revision = page.select("input[name=revision]").val();
        String updatedLabel = "[[hike|English hiking path]]";
        mvc.perform(submit(TRANSLATION).param("revision", revision).param("title", "English trail")
                        .param("summary", "English summary").param("whomItSuits", "Families")
                        .param("signatureExperience", sourceCopy.signatureExperience())
                        .param("itinerary", "<p>Day one</p><p>" + updatedLabel + "</p>"))
                .andExpect(redirectedUrl(TRANSLATION));
        verify(tours).saveLanguageEdition(eq(3L), eq(TourLanguage.EN), eq(revision),
                argThat(copy -> copy.signatureExperience().contains(imageMarker)
                        && copy.itinerary().contains(updatedLabel)), eq(Map.of()), eq(Map.of()), isNull(), eq(Map.of()));

        mvc.perform(get(TRANSLATION + "/reference/HY").with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(content().string(containsString("Լեռնային քայլք")));
        mvc.perform(get(TRANSLATION + "/reference/RU").with(user("editor")).param("lang", "en"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldIgnoreCopyRequestWhenTargetEditionAlreadyExists() throws Exception {
        var savedTarget = new LanguageEditionValues(LanguageEditionStatus.DRAFT,
                new LanguageEditionCopy("Saved English", "Saved summary", "Families", "Picnic", "Trail"));
        var source = new LanguageEditionValues(LanguageEditionStatus.PUBLISHED,
                new LanguageEditionCopy("Published Armenian", "Source summary", "Families", "Lake", "Route"));
        when(queries.languageEdition(3, TourLanguage.EN)).thenReturn(Optional.of(savedTarget));
        when(queries.languageEdition(3, TourLanguage.HY)).thenReturn(Optional.of(source));
        when(queries.languageEditionSummaries(3)).thenReturn(List.of(
                new LanguageEditionSummary(TourLanguage.HY, LanguageEditionStatus.PUBLISHED, source.copy().title()),
                new LanguageEditionSummary(TourLanguage.EN, LanguageEditionStatus.DRAFT, savedTarget.copy().title()),
                new LanguageEditionSummary(TourLanguage.RU, null, null)));

        var page = Jsoup.parse(mvc.perform(get(TRANSLATION).with(user("editor")).param("lang", "en")
                        .param("copyFromLanguage", "HY"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(page.select("#title").val()).isEqualTo("Saved English");
        assertThat(page.select("[data-edition-copy-form]")).isEmpty();
        verify(queries, never()).languageEdition(3, TourLanguage.HY);
    }

    @Test
    void shouldRenderServerEvaluatedPublicationBlockersOutsideStickyActions() throws Exception {
        when(tours.publicationBlockers(eq(3L), eq(TourLanguage.EN), any(LanguageEditionCopy.class), anyMap(), anyMap()))
                .thenReturn(List.of("editor.readiness.countries", "editor.readiness.itineraryReferences"));

        var page = Jsoup.parse(mvc.perform(get(TRANSLATION).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(page.select(".staff-publication-readiness [data-readiness-level=blocking] h3").text())
                .isEqualTo("! Must fix");
        assertThat(page.select(".staff-publication-readiness [data-readiness-level=blocking] li").eachText())
                .containsExactly("Choose at least one country.",
                        "Fix itinerary replacement references using the matching activities.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"hy", "en", "ru"})
    void shouldRenderLocalizedItinerarySwapChipsWithNoJavaScriptMarkers(String language) throws Exception {
        var substitutions = new TourOption.Values(TourOption.Kind.SUBSTITUTION, "forest-trail",
                "Անտառային արահետ", "Forest trail", "Лесная тропа", 0);
        var substitution = new TourOption(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5)),
                "forest-trail-swap", substitutions);
        var extra = new TourOption(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5)),
                "lake-excursion", EXTRA);
        when(options.list(3)).thenReturn(List.of(substitution, extra));

        String editionPath = TOUR_PATH + "/editions/" + language.toUpperCase(Locale.ROOT);
        var page = Jsoup.parse(mvc.perform(get(editionPath).with(user("editor")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        String label = switch (language) {
            case "hy" -> substitutions.hy();
            case "en" -> substitutions.en();
            case "ru" -> substitutions.ru();
            default -> throw new IllegalStateException("Unexpected language: " + language);
        };
        String marker = "[[forest-trail|" + label + "]]";
        var toolbar = page.selectFirst("[data-rich-text-toolbar]");
        assertThat(toolbar).isNotNull();
        assertThat(toolbar.select("[role=group]")).extracting(group -> group.select("[data-rt-cmd]").size())
                .containsExactly(3, 4, 3, 2);
        assertThat(toolbar.select("button[data-rt-cmd]")).hasSize(12);
        assertThat(toolbar.select("button[data-rt-cmd] svg[aria-hidden=true]")).hasSize(12);
        assertThat(toolbar.select(".rich-text-btn.focus-ring")).isEmpty();
        assertThat(page.select("[data-rich-text-source-help]").text()).contains("[image:");
        assertThat(page.select("[data-rich-text-source-help][hidden]")).isEmpty();
        var chip = page.selectFirst("[data-itinerary-swap]");
        assertThat(chip).isNotNull();
        assertThat(chip.closest("[data-rich-text-field]")).isNotNull();
        assertThat(chip.hasAttr("hidden")).isTrue();
        assertThat(chip.attr("data-itinerary-swap")).isEqualTo(marker);
        assertThat(chip.text()).isEqualTo(label);
        var markerText = page.selectFirst(".itinerary-swap-marker");
        assertThat(markerText).isNotNull();
        assertThat(markerText.text()).isEqualTo(marker);
    }

    @Test
    void shouldSaveTourAndSwitchToRequestedLanguage() throws Exception {
        mvc.perform(submit(TRANSLATION).param("revision", TEMPLATE_REVISION).param("title", "Valley walk")
                        .param("summary", "A mountain valley walk").param("whomItSuits", "Families")
                        .param("signatureExperience", "A lake picnic").param("itinerary", "A two-day hike")
                        .param("switchToLanguage", "RU"))
                .andExpect(redirectedUrl(TOUR_PATH + "/editions/RU"));
    }

    @Test
    void shouldOmitTourWorkbenchRailWhenCreating() throws Exception {
        var document = Jsoup.parse(mvc.perform(get(TOURS + "/new").with(user("editor"))
                        .cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(document.select(".staff-page-header h1").text()).isEqualTo("New tour template");
        assertThat(document.select(".staff-form-footer")).hasSize(1);
        assertThat(document.select(".staff-workbench-rail, .staff-language-rail, .staff-sub-resource-card, .staff-record-danger-card"))
                .isEmpty();
    }

    @Test
    void shouldRenderTourSubResourcesWithSharedCardsBreadcrumbsAndSubmitTypes() throws Exception {
        for (var page : List.of(Map.entry(RATES, "Seasonal rates"),
                Map.entry(OPTIONS, "Itinerary options"))) {
            var document = Jsoup.parse(mvc.perform(get(page.getKey()).with(user("editor"))
                            .cookie(new Cookie("language", "en")))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

            assertThat(document.select(".staff-breadcrumbs a[href='" + TOUR_PATH + "']")).hasSize(1);
            assertThat(document.select(".staff-page-header h1").text()).isEqualTo(page.getValue());
            assertThat(document.select(".staff-card")).isNotEmpty();
            assertThat(document.select(".staff-card a.btn-secondary")).isNotEmpty();
            assertThat(document.select(".staff-card form button.btn-danger-outline[type=submit]")).isNotEmpty();
            assertThat(document.select(".staff-card form button.btn-secondary")).isEmpty();
            assertThat(document.select(".staff-form-card")).hasSize(1);
            assertThat(document.select(".staff-form-footer")).hasSize(1);
            assertThat(document.select("button:not([type=submit])")).isEmpty();
            assertThat(document.outerHtml()).doesNotContain("border-basalt/20");
            if (page.getKey().equals(RATES)) {
                assertThat(document.select("form[hx-select], form[hx-target], form[hx-swap]")).isEmpty();
            }
        }
    }

    @Test
    void shouldRenderTourCountryAssignmentsWithBreadcrumbAndSharedFormFooter() throws Exception {
        when(templateRepository.findById(3L)).thenReturn(Optional.of(
                new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5))));
        when(countries.assignmentChoices()).thenReturn(List.of());
        when(subregions.assignmentChoices()).thenReturn(List.of());

        var document = Jsoup.parse(mvc.perform(get(TOUR_PATH + "/countries").with(user("editor"))
                        .cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(document.select(".staff-breadcrumbs a[href='" + TOUR_PATH + "']")).hasSize(1);
        assertThat(document.select(".staff-page-header h1").text()).isEqualTo("Assign countries");
        assertThat(document.select(".staff-form-footer")).hasSize(1);
        assertThat(document.select("button:not([type=submit])")).isEmpty();
    }

    @Test
    void shouldShowEditorLinksOnlyToStaffWithEditorRole() throws Exception {
        mvc.perform(get("/staff").with(user("agent")))
                .andExpect(content().string(not(containsString("/staff/editor/"))));
        for (String login : List.of("editor", "both")) {
            mvc.perform(get("/staff").with(user(login)))
                    .andExpect(content().string(containsString("href=\"" + TOURS + "\"")));
        }
    }

    @Test
    void shouldShowOnlyTheAvailablePublicationAction() throws Exception {
        var copy = new LanguageEditionCopy("Walking", "Summary", "Families", "Picnic", "Trail");
        for (LanguageEditionStatus state : LanguageEditionStatus.values()) {
            when(queries.languageEdition(3, TourLanguage.EN)).thenReturn(Optional.of(new LanguageEditionValues(state, copy)));
            when(queries.languageEditionSummaries(3)).thenReturn(Arrays.stream(TourLanguage.values())
                    .map(language -> language == TourLanguage.EN
                            ? new LanguageEditionSummary(language, state, copy.title())
                            : new LanguageEditionSummary(language, null, null))
                    .toList());
            String allowed = state == LanguageEditionStatus.PUBLISHED ? "/withdraw" : "/publish";
            String unavailable = state == LanguageEditionStatus.PUBLISHED ? "/publish" : "/withdraw";
            mvc.perform(get(TRANSLATION).with(user("editor")))
                    .andExpect(content().string(containsString("data-status=\"" + state + "\"")))
                    .andExpect(content().string(containsString("action=\"" + TRANSLATION + allowed + "\"")))
                    .andExpect(content().string(not(containsString("data-edition-action=\""
                            + unavailable.substring(1) + "\""))));
        }
    }

    @Test
    void shouldRenderRussianOptionLabelAndRejectFractionalAmd() throws Exception {
        mvc.perform(get(OPTIONS).with(user("editor")).cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk()).andExpect(content().string(containsString(EXTRA.ru())));
        mvc.perform(optionSubmit(OPTIONS, "7.50").param("optionKey", "lake-excursion"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Enter a whole amount in AMD.")));
        verify(options, never()).create(anyLong(), anyString(), any());
    }

    @Test
    void shouldSubmitSignedWholeAmdAndPreserveConflictingEdit() throws Exception {
        mvc.perform(optionSubmit(OPTIONS, "-7002").param("optionKey", "lake-excursion"))
                .andExpect(redirectedUrl(OPTIONS));
        var update = new TourOption.Values(EXTRA.kind(), null, EXTRA.hy(), EXTRA.en(), EXTRA.ru(), -7002L);
        verify(options).create(3, "lake-excursion", update);

        String path = OPTION_PATH;
        doThrow(new CatalogEditException(CatalogEditException.Code.STALE_EDIT))
                .when(options).update(3, OPTION_PUBLIC_ID, EXTRA, update);
        mvc.perform(optionSubmit(path, "-7002").param("revision", revision(path)).header("HX-Request", "true"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("This record changed. Reload the page before trying again.")))
                .andExpect(content().string(containsString("href=\"" + path + "\">Reload editor</a>")))
                .andExpect(content().string(containsString("value=\"-7002\"")));
    }

    @ParameterizedTest(name = "GET {0} as {1}")
    @MethodSource("editorGetRequests")
    void shouldRequireEditorRoleForEveryEditorPage(String path, EditorAccess account) throws Exception {
        assertEditorAccess(get(path), account);
    }

    @ParameterizedTest(name = "POST {0} as {1}")
    @MethodSource("editorPostRequests")
    void shouldRequireEditorRoleAndCsrfForEveryEditorSubmission(String path, EditorAccess account) throws Exception {
        // Submit invalid form data so an authorized request renders the form without saving anything.
        assertEditorAccess(post(path).with(csrf()).param("pace", "invalid"), account);
        mvc.perform(post(path).param("pace", "invalid").with(account.principal())).andExpect(status().isForbidden());
    }

    @Test
    void shouldRetireLegacyTourLanguageEditionRoute() throws Exception {
        String legacy = TOUR_PATH + "/translations/EN";
        String imageId = UUID.randomUUID().toString();
        List<String> retiredPaths = List.of(legacy, legacy + "/publish", legacy + "/withdraw",
                legacy + "/media/" + imageId + "/replace", legacy + "/gallery/" + imageId + "/DELETE");

        for (String path : retiredPaths) {
            mvc.perform(get(path).with(user("editor"))).andExpect(status().isNotFound());
            mvc.perform(post(path).with(user("editor")).with(csrf()))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void shouldRetireNumericTourEditorReferences() throws Exception {
        for (String path : List.of(TOURS + "/3", TOURS + "/3/editions/EN", TOURS + "/3/rates",
                TOURS + "/3/rates/11", TOURS + "/3/options/12", TOURS + "/3/countries", TAGS + "/7")) {
            mvc.perform(get(path).with(user("editor"))).andExpect(status().isNotFound());
        }
    }

    @Test
    void shouldRetireNumericServiceEditorReferences() throws Exception {
        String root = "/staff/editor/services/3";
        for (String path : List.of(root, root + "/editions/EN", root + "/delete")) {
            mvc.perform(get(path).with(user("editor"))).andExpect(status().isNotFound());
        }
    }

    private void assertEditorAccess(MockHttpServletRequestBuilder request, EditorAccess account) throws Exception {
        var result = mvc.perform(request.with(account.principal()));
        switch (account) {
            case ANONYMOUS -> result.andExpect(status().isFound()).andExpect(redirectedUrl("/staff/login"));
            case DISABLED, AGENT_ONLY -> result.andExpect(status().isForbidden());
            case EDITOR_ONLY, DUAL_ROLE -> result.andExpect(status().isOk())
                    .andExpect(handler().handlerType(CatalogEditorController.class));
        }
    }

    @Test
    void shouldListLocalizedTagsAndRenderCsrfOnCreate() throws Exception {
        mvc.perform(get(TAGS).cookie(new Cookie("language", "hy")).with(user("editor")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Քայլք")))
                .andExpect(content().string(containsString("Պիտակի անվանում")))
                .andExpect(content().string(containsString("Պիտակի տեսակ")))
                .andExpect(content().string(containsString("Պիտակի կոդ")));
        mvc.perform(get(TAGS).cookie(new Cookie("language", "en")).with(user("editor")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Walking")))
                .andExpect(content().string(containsString("Tag name")))
                .andExpect(content().string(containsString("Tag type")))
                .andExpect(content().string(containsString("Tag code")));
        mvc.perform(get(TAGS).cookie(new Cookie("language", "ru")).with(user("editor")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Прогулки")))
                .andExpect(content().string(containsString("Название тега")))
                .andExpect(content().string(containsString("Тип тега")))
                .andExpect(content().string(containsString("Код тега")));
        String createHtml = formHtml(TAGS + "/new");
        assertTrue(createHtml.contains("Tag type"));
        assertTrue(createHtml.contains("Tag code"));
        assertTrue(createHtml.contains("Name in Armenian"));
        assertTrue(createHtml.contains("Name in English"));
        assertTrue(createHtml.contains("Name in Russian"));
        String editHtml = formHtml(TAG_PATH);
        assertTrue(editHtml.contains("Tag name"));
        assertTrue(editHtml.contains("Walking"));
        assertTrue(editHtml.contains("Tag type"));
        assertTrue(editHtml.contains("Tag code"));
        assertTrue(editHtml.contains("Name in Armenian"));
        assertTrue(editHtml.contains("Name in English"));
        assertTrue(editHtml.contains("Name in Russian"));
        mvc.perform(get(TOURS).with(user("both")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(TOUR_PATH)))
                .andExpect(content().string(containsString("Քայլարշավ")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"hy", "en", "ru"})
    void shouldRenderTagAndTagTypeFormsInTheUnifiedWorkbench(String language) throws Exception {
        String newTagTitle = messages.getMessage("editor.tag.new", null, Locale.forLanguageTag(language));
        var newTag = Jsoup.parse(mvc.perform(get(TAGS + "/new").with(user("editor")).param("lang", language))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(newTag.select("main#staff-main.staff-entity-workbench")).hasSize(1);
        assertThat(newTag.select("h1").text()).isEqualTo(newTagTitle);
        assertThat(newTag.select(".staff-breadcrumbs [aria-current=page]").text()).isEqualTo(newTagTitle);
        assertThat(newTag.select(".staff-breadcrumbs a").attr("href")).isEqualTo(TAGS);
        assertThat(newTag.select(".staff-workbench-layout")).hasSize(1);
        assertThat(newTag.select(".staff-workbench-rail")).isEmpty();
        assertThat(newTag.select("form.staff-form-card[method=post][action='" + TAGS + "/new']")).hasSize(1);
        assertThat(newTag.select("form input[name=hy], form input[name=en], form input[name=ru]")).hasSize(3);
        assertThat(newTag.select(".staff-form-footer button[type=submit]")).hasSize(1);
        assertThat(newTag.select(".staff-form-footer a.btn-secondary").attr("href")).isEqualTo(TAGS);
        assertThat(newTag.select(".staff-language-badge, .staff-publication-status, [data-status]")).isEmpty();
        assertThat(newTag.select("nav:not([aria-label])")).isEmpty();

        var editTag = Jsoup.parse(mvc.perform(get(TAG_PATH).with(user("editor")).param("lang", language))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String localizedTagName = switch (language) {
            case "hy" -> "Քայլք";
            case "en" -> "Walking";
            case "ru" -> "Прогулки";
            default -> throw new IllegalStateException("Unexpected language: " + language);
        };
        assertThat(editTag.select("h1").text()).isEqualTo(localizedTagName);
        assertThat(editTag.select(".staff-breadcrumbs [aria-current=page]").text()).isEqualTo(localizedTagName);
        assertThat(editTag.select(".staff-workbench-layout.has-rail .staff-record-danger-card"
                + " a.btn-danger-outline").attr("href")).isEqualTo(TAG_PATH + "/delete");
        assertThat(editTag.select(".staff-record-danger-card .staff-record-creator")).isEmpty();
        assertThat(editTag.text()).doesNotContain("Unknown creator", "Created by");
        assertThat(editTag.select("form input[name=hy], form input[name=en], form input[name=ru]")).hasSize(3);
        assertThat(editTag.select(".staff-form-footer button[type=submit]")).hasSize(1);
        assertThat(editTag.select(".staff-form-footer a.btn-secondary").attr("href")).isEqualTo(TAGS);
        assertThat(editTag.select(".staff-language-badge, .staff-publication-status, [data-status]")).isEmpty();
        assertThat(editTag.select("nav:not([aria-label])")).isEmpty();

        String newTagTypeTitle = messages.getMessage("editor.tagType.new", null, Locale.forLanguageTag(language));
        var tagType = Jsoup.parse(mvc.perform(get(TAGS + "/types/new").with(user("editor")).param("lang", language))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(tagType.select("main#staff-main.staff-entity-workbench")).hasSize(1);
        assertThat(tagType.select("h1").text()).isEqualTo(newTagTypeTitle);
        assertThat(tagType.select(".staff-breadcrumbs [aria-current=page]").text()).isEqualTo(newTagTypeTitle);
        assertThat(tagType.select(".staff-breadcrumbs a").attr("href")).isEqualTo(TAGS);
        assertThat(tagType.select(".staff-workbench-rail")).isEmpty();
        assertThat(tagType.select("form.staff-form-card[method=post][action='" + TAGS + "/types/new']")).hasSize(1);
        assertThat(tagType.select("form input[name=hy], form input[name=en], form input[name=ru]")).hasSize(3);
        assertThat(tagType.select(".staff-form-footer button[type=submit]")).hasSize(1);
        assertThat(tagType.select(".staff-form-footer a.btn-secondary").attr("href")).isEqualTo(TAGS);
        assertThat(tagType.select(".staff-language-badge, .staff-publication-status, [data-status]")).isEmpty();
        assertThat(tagType.select("nav:not([aria-label])")).isEmpty();
    }

    @Test
    void shouldCreateAndEditTagLabelsAndRejectBlankOrForgedInputs() throws Exception {
        var newLabels = new TagLabels("Արահետ", "Trail", "Тропа");
        when(tags.createTagInCategory("trail", "GROUP_TYPE", newLabels)).thenReturn(7L);
        mvc.perform(submit(TAGS + "/new").param("code", "trail").param("category", "GROUP_TYPE")
                        .param("hy", newLabels.hy()).param("en", newLabels.en()).param("ru", newLabels.ru()))
                .andExpect(redirectedUrl(TAG_PATH));
        verify(tags).createTagInCategory("trail", "GROUP_TYPE", newLabels);
        String revision = revision(TAG_PATH);
        mvc.perform(submit(TAG_PATH).param("code", "walk").param("category", "INTEREST")
                        .param("revision", revision).param("hy", newLabels.hy()).param("en", newLabels.en())
                        .param("ru", newLabels.ru()))
                .andExpect(redirectedUrl(TAG_PATH));
        verify(tags).updateTag(7, TagLabels.from(queries.tag(TAG_PUBLIC_ID)), newLabels);

        // Missing or blank translations must be rejected on create and edit.
        mvc.perform(submit(TAGS + "/new").param("code", "trail").param("category", "GROUP_TYPE"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("This field is required.")));
        mvc.perform(submit(TAG_PATH).param("code", "walk").param("category", "INTEREST")
                        .param("revision", revision).param("hy", " ").param("en", "Trail").param("ru", ""))
                .andExpect(status().isOk()).andExpect(content().string(containsString("This field is required.")));

        // Forged categories and codes must be rejected on create and edit.
        when(tags.createTagInCategory("pace-hack", "PACE", newLabels))
                .thenThrow(new CatalogEditException(CatalogEditException.Code.INVALID_VALUE, "category"));
        mvc.perform(submit(TAGS + "/new").param("code", "pace-hack").param("category", "PACE")
                        .param("hy", newLabels.hy()).param("en", newLabels.en()).param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")));
        verify(tags).createTagInCategory("pace-hack", "PACE", newLabels);
        when(tags.createTagInCategory("bogus", "FORGED", newLabels))
                .thenThrow(new CatalogEditException(CatalogEditException.Code.INVALID_VALUE, "category"));
        mvc.perform(submit(TAGS + "/new").param("code", "bogus").param("category", "FORGED")
                        .param("hy", newLabels.hy()).param("en", newLabels.en()).param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")));
        verify(tags).createTagInCategory("bogus", "FORGED", newLabels);
        mvc.perform(submit(TAG_PATH).param("code", "walk").param("category", "GROUP_TYPE")
                        .param("revision", revision).param("hy", newLabels.hy()).param("en", newLabels.en())
                        .param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")));
        mvc.perform(submit(TAG_PATH).param("code", "walk").param("category", "PACE")
                        .param("revision", revision).param("hy", newLabels.hy()).param("en", newLabels.en())
                        .param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")));
        mvc.perform(submit(TAG_PATH).param("code", "walk").param("category", "FORGED")
                        .param("revision", revision).param("hy", newLabels.hy()).param("en", newLabels.en())
                        .param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")));
        mvc.perform(submit(TAG_PATH).param("code", "hacked").param("category", "INTEREST")
                        .param("revision", revision).param("hy", newLabels.hy()).param("en", newLabels.en())
                        .param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")));

        // Stale-edit conflict behavior remains unchanged and preserves submitted labels.
        var staleTag = Jsoup.parse(mvc.perform(submit(TAG_PATH).param("code", "walk").param("category", "INTEREST")
                        .param("revision", "stale").param("hy", "Նոր").param("en", "New name").param("ru", "Новое"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Reload the page before trying again.")))
                .andExpect(content().string(containsString("href=\"" + TAG_PATH + "\">Reload editor</a>")))
                .andExpect(content().string(containsString("value=\"New name\"")))
                .andReturn().getResponse().getContentAsString());
        assertThat(staleTag.select("#editor-domain-error.staff-alert-error[role=alert]")).hasSize(1);
        assertThat(staleTag.select("#editor-domain-error a.btn-secondary[href='" + TAG_PATH + "']")).hasSize(1);
        assertThat(staleTag.select(".panel, .button-secondary")).isEmpty();

        verifyNoMoreInteractions(tags);
    }

    @Test
    void shouldCreateTagTypesAsEditorAndOfferLocalizedTypeWhenCreatingTag() throws Exception {
        String path = TAGS + "/types/new";
        var labels = new TagLabels("Մատչելիություն", "Accessibility", "Доступность");
        mvc.perform(get(path).with(user("agent"))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(user("editor")).cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andExpect(content().string(containsString("New tag type")));
        mvc.perform(submit(path).param("code", "lowercase")
                        .param("hy", labels.hy()).param("en", labels.en()).param("ru", labels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Enter a code in uppercase letters")));
        verifyNoInteractions(tags);
        mvc.perform(submit(path).param("code", "ACCESSIBILITY")
                        .param("hy", labels.hy()).param("en", labels.en()).param("ru", labels.ru()))
                .andExpect(redirectedUrl(TAGS));
        verify(tags).createTagType("ACCESSIBILITY", labels);

        when(queries.customTagTypeLabels(TourLanguage.EN)).thenReturn(Map.of("ACCESSIBILITY", labels.en()));
        mvc.perform(get(TAGS + "/new").with(user("editor")).cookie(new Cookie("language", "en")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"ACCESSIBILITY\">Accessibility</option>")));
    }

    @Test
    void shouldGroupTourTagPickerByTypeExcludePaceAndShowLocalizedNames() throws Exception {
        var interest = new Tag("walk", TagCategory.INTEREST, "Քայլք", "Walking", "Прогулки");
        ReflectionTestUtils.setField(interest, "id", 7L);
        ReflectionTestUtils.setField(interest, "publicId", TAG_PUBLIC_ID);
        var budget = new Tag("midrange", TagCategory.BUDGET_BAND, "Միջին", "Midrange", "Средний");
        ReflectionTestUtils.setField(budget, "id", 8L);
        ReflectionTestUtils.setField(budget, "publicId", UUID.fromString("00000000-0000-0000-0000-000000000008"));
        var accessible = new Tag("step-free", "ACCESSIBILITY", "Առանց աստիճանների", "Step-free", "Без ступеней");
        ReflectionTestUtils.setField(accessible, "id", 10L);
        ReflectionTestUtils.setField(accessible, "publicId", UUID.fromString("00000000-0000-0000-0000-000000000010"));
        when(queries.tagGroups()).thenReturn(List.of(
                new CatalogEditorQueries.TagGroup("INTEREST", List.of(interest)),
                new CatalogEditorQueries.TagGroup("BUDGET_BAND", List.of(budget)),
                new CatalogEditorQueries.TagGroup("ACCESSIBILITY", List.of(accessible))));
        when(queries.customTagTypeLabels(TourLanguage.EN)).thenReturn(Map.of("ACCESSIBILITY", "Accessibility"));

        String html = mvc.perform(get(TOURS + "/new").with(user("editor")).cookie(new Cookie("language", "en")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(Pattern.compile("<fieldset[^>]*>\\s*<legend[^>]*>Interest</legend>.*?Walking.*?</fieldset>",
                Pattern.DOTALL).matcher(html).find(), "Expected Interest fieldset containing Walking");
        assertTrue(Pattern.compile("<fieldset[^>]*>\\s*<legend[^>]*>Budget range</legend>.*?Midrange.*?</fieldset>",
                Pattern.DOTALL).matcher(html).find(), "Expected Budget range fieldset containing Midrange");
        assertTrue(Pattern.compile("<fieldset[^>]*>\\s*<legend[^>]*>Accessibility</legend>.*?Step-free.*?</fieldset>",
                Pattern.DOTALL).matcher(html).find(), "Expected Accessibility fieldset containing Step-free");
        assertTrue(!html.contains(">Pace</legend>") && !html.contains("name=\"tagIds\" value=\"9\""),
                "Pace must not appear in the tour tag picker");
        assertTrue(html.contains("value=\"" + TAG_PUBLIC_ID + "\""), html);

        String ruHtml = mvc.perform(get(TOUR_PATH).with(user("editor")).cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(ruHtml.contains("Прогулки") && ruHtml.contains("Средний"));
    }

    @Test
    void shouldSaveTemplateFieldsAndTagsTogetherAndRejectInvalidMonthsOrForgedTags() throws Exception {
        formHtml(TOURS + "/new");
        var values = new TemplateValues(new TemplateDetails(TourPace.ACTIVE, Set.of(5, 6)), Set.of(TAG_PUBLIC_ID));
        when(tours.createTemplate(values.details(), values.tagIds(), "editor", null)).thenReturn(3L);
        mvc.perform(submit(TOURS + "/new").param("pace", "ACTIVE").param("suitableMonths", "5", "6")
                        .param("tagIds", TAG_PUBLIC_ID.toString()))
                .andExpect(redirectedUrl(TOUR_PATH));
        mvc.perform(submit(TOUR_PATH).param("revision", revision(TOUR_PATH))
                        .param("pace", "ACTIVE").param("suitableMonths", "5", "6")
                        .param("tagIds", TAG_PUBLIC_ID.toString()))
                .andExpect(redirectedUrl(TOUR_PATH));
        verify(tours).updateTemplate(3, TEMPLATE_REVISION, values, NO_COVER_CHANGE);
        mvc.perform(submit(TOURS + "/new").param("suitableMonths", "13"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Choose a valid option.")));

        UUID forgedTagPublicId = UUID.fromString("00000000-0000-0000-0000-000000000999");
        var forgedValues = new TemplateValues(new TemplateDetails(TourPace.RELAXED, Set.of(5)), Set.of(forgedTagPublicId));
        when(tours.createTemplate(forgedValues.details(), forgedValues.tagIds(), "editor", null))
                .thenThrow(new CatalogEditException(CatalogEditException.Code.INVALID_VALUE, "tagIds"));
        mvc.perform(submit(TOURS + "/new").param("pace", "RELAXED").param("suitableMonths", "5")
                        .param("tagIds", forgedTagPublicId.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")))
                .andExpect(content().string(containsString("Assigned tags")));
    }

    @Test
    void shouldRenderAndToggleFeaturedCheckboxForEditorsOnly() throws Exception {
        String createHtml = formHtml(TOURS + "/new");
        assertTrue(createHtml.contains("Feature on homepage"));
        assertTrue(createHtml.contains("name=\"featured\""));

        mvc.perform(get(TOUR_PATH).with(user("editor")).cookie(new Cookie("language", "hy")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ցուցադրել գլխավոր էջում")));
        mvc.perform(get(TOUR_PATH).with(user("editor")).cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Показывать на главной странице")));

        var featuredValues = new TemplateValues(new TemplateDetails(TourPace.RELAXED, Set.of(5), true),
                Set.of(TAG_PUBLIC_ID));
        when(tours.sharedPreview(3)).thenReturn(sharedPreview(featuredValues));
        String checkedHtml = mvc.perform(get(TOUR_PATH).with(user("editor")).cookie(new Cookie("language", "en")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(Pattern.compile("<input[^>]*id=\"featured\"[^>]*checked=\"checked\"").matcher(checkedHtml).find());

        when(tours.sharedPreview(3)).thenReturn(sharedPreview(TEMPLATE));
        mvc.perform(submit(TOUR_PATH).param("revision", revision(TOUR_PATH))
                        .param("pace", "RELAXED").param("suitableMonths", "5")
                        .param("tagIds", TAG_PUBLIC_ID.toString())
                        .param("featured", "on"))
                .andExpect(redirectedUrl(TOUR_PATH));
        verify(tours).updateTemplate(3, TEMPLATE_REVISION, featuredValues, NO_COVER_CHANGE);

        when(tours.sharedPreview(3)).thenReturn(sharedPreview(featuredValues));
        mvc.perform(submit(TOUR_PATH).param("revision", revision(TOUR_PATH))
                        .param("pace", "RELAXED").param("suitableMonths", "5")
                        .param("tagIds", TAG_PUBLIC_ID.toString())
                        .param("_featured", "on"))
                .andExpect(redirectedUrl(TOUR_PATH));
        verify(tours).updateTemplate(3, TEMPLATE_REVISION, TEMPLATE, NO_COVER_CHANGE);

        mvc.perform(post(TOUR_PATH).with(user("agent")).with(csrf()).param("featured", "on"))
                .andExpect(status().isForbidden());
        mvc.perform(post(TOUR_PATH).with(csrf()).param("featured", "on"))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/staff/login"));
    }

    @Test
    void shouldSavePartialTranslationAndRejectStaleEdits() throws Exception {
        assertTrue(formHtml(TRANSLATION).contains("enctype=\"multipart/form-data\""));
        String revision = revision(TRANSLATION);
        mvc.perform(submit(TRANSLATION).param("revision", revision).param("title", "Walking tour"))
                .andExpect(redirectedUrl(TRANSLATION));
        verify(tours).saveLanguageEdition(3, TourLanguage.EN, revision,
                new LanguageEditionCopy("Walking tour", "", "", "", ""), Map.of(), Map.of(), null, Map.of());
        doThrow(new CatalogEditException(STALE_EDIT)).when(tours).saveLanguageEdition(eq(3L), eq(TourLanguage.EN),
                eq("old"), any(LanguageEditionCopy.class), eq(Map.of()), eq(Map.of()), isNull(), eq(Map.of()));
        mvc.perform(submit(TRANSLATION).param("revision", "old").param("title", "Unsaved copy"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the page")))
                .andExpect(content().string(containsString("class=\"staff-alert-error\"")))
                .andExpect(content().string(containsString("id=\"editor-domain-error\"")))
                .andExpect(content().string(containsString("href=\"" + TRANSLATION + "\"")))
                .andExpect(content().string(containsString("value=\"Unsaved copy\"")));
        mvc.perform(submit(TRANSLATION).param("title", "No revision"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Reload the page")));
        verify(tours).saveLanguageEdition(3, TourLanguage.EN, "old",
                new LanguageEditionCopy("Unsaved copy", "", "", "", ""), Map.of(), Map.of(), null, Map.of());
        verify(tours, atLeastOnce()).publicationBlockers(anyLong(), eq(TourLanguage.EN),
                any(LanguageEditionCopy.class), anyMap(), anyMap());
        verifyNoMoreInteractions(tours);
    }

    @Test
    void shouldSaveTheSubmittedTourCopyBeforePublishing() throws Exception {
        String original = "a".repeat(64);
        mvc.perform(submit(TRANSLATION + "/publish").param("revision", original)
                        .param("title", "Submitted tour")
                        .param("summary", "Submitted summary")
                        .param("whomItSuits", "Families")
                        .param("signatureExperience", "A lake picnic")
                        .param("itinerary", "A two-day hiking trail"))
                .andExpect(redirectedUrl(TRANSLATION));

        verify(tours).saveAndPublishLanguageEdition(3, TourLanguage.EN, original,
                new LanguageEditionCopy("Submitted tour", "Submitted summary", "Families",
                        "A lake picnic", "A two-day hiking trail"), Map.of(), Map.of(), null, Map.of());
    }

    @Test
    void shouldRenderMissingPublicationFieldsAndAllowPublishAndWithdraw() throws Exception {
        var draft = new LanguageEditionValues(LanguageEditionStatus.DRAFT, new LanguageEditionCopy("Walking", "", "", "", ""));
        when(queries.languageEdition(3, TourLanguage.EN)).thenReturn(Optional.of(draft));
        when(tours.transitionLanguageEdition(3, TourLanguage.EN, copyRevision(Optional.of(draft)), true)).thenThrow(
                new CatalogEditException(REQUIRED_FOR_PUBLICATION, "summary", "countries"));
        mvc.perform(submit(TRANSLATION + "/publish").param("revision", revision(TRANSLATION)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Complete these fields")))
                .andExpect(content().string(containsString("Countries")));
        var copy = new LanguageEditionCopy("Walking", "Summary", "Families", "Picnic", "Trail");
        var complete = new LanguageEditionValues(LanguageEditionStatus.DRAFT, copy);
        when(queries.languageEdition(3, TourLanguage.EN)).thenReturn(Optional.of(complete));
        mvc.perform(submit(TRANSLATION + "/publish").param("revision", revision(TRANSLATION)))
                .andExpect(redirectedUrl(TRANSLATION));
        verify(tours).transitionLanguageEdition(3, TourLanguage.EN, copyRevision(Optional.of(complete)), true);
        var published = new LanguageEditionValues(LanguageEditionStatus.PUBLISHED, copy);
        when(queries.languageEdition(3, TourLanguage.EN)).thenReturn(Optional.of(published));
        mvc.perform(submit(TRANSLATION + "/withdraw").param("revision", revision(TRANSLATION)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Confirm withdrawal")));
        verify(tours, never()).transitionLanguageEdition(3, TourLanguage.EN, copyRevision(Optional.of(published)), false);
        mvc.perform(submit(TRANSLATION + "/withdraw").param("revision", copyRevision(Optional.of(published)))
                        .param("withdrawalChoice", "confirm").param("title", copy.title())
                        .param("summary", copy.summary()).param("whomItSuits", copy.whomItSuits())
                        .param("signatureExperience", copy.signatureExperience()).param("itinerary", copy.itinerary()))
                .andExpect(redirectedUrl(TRANSLATION));
        verify(tours).transitionLanguageEdition(3, TourLanguage.EN, copyRevision(Optional.of(published)), false);
    }

    @Test
    void shouldAddEditAndRemoveSeasonalRate() throws Exception {
        var original = new RateValues(LocalDate.parse("2027-05-01"), LocalDate.parse("2027-05-31"), 1500L);
        var row = new SeasonalRate(new TourTemplate(TourPace.ACTIVE, Set.of(), Set.of()),
                original.startDate(), original.endDate(), original.amountAmd());
        ReflectionTestUtils.setField(row, "id", 11L);
        ReflectionTestUtils.setField(row, "publicId", RATE_PUBLIC_ID);
        when(queries.rates(3)).thenReturn(List.of(row));
        when(queries.rate(3, RATE_PUBLIC_ID)).thenReturn(Optional.of(row));
        formHtml(RATES);
        mvc.perform(rateSubmit(RATES, "1500")).andExpect(redirectedUrl(RATES));
        verify(rates).createRate(3, original);
        String revision = revision(RATE_PATH);
        mvc.perform(rateSubmit(RATE_PATH, "1900").param("revision", revision))
                .andExpect(redirectedUrl(RATES));
        verify(rates).updateRate(3, RATE_PUBLIC_ID, original, new RateValues(original.startDate(), original.endDate(), 1900L));
        mvc.perform(submit(RATE_PATH + "/remove").param("revision", revision)).andExpect(redirectedUrl(RATES));
        verify(rates).deleteRate(3, RATE_PUBLIC_ID, original);
    }

    @Test
    void shouldShowOverlapInlineWithSubmittedValuesAndValidateAmounts() throws Exception {
        when(rates.createRate(eq(3L), any())).thenThrow(new CatalogEditException(RATE_OVERLAP, "startDate", "endDate"));
        mvc.perform(rateSubmit(RATES, "1500").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("aria-describedby=\"editor-domain-error\"")))
                .andExpect(content().string(containsString("This date range overlaps another seasonal rate.")))
                .andExpect(content().string(containsString("value=\"2027-05-01\"")))
                .andExpect(content().string(containsString("value=\"2027-05-31\"")))
                .andExpect(content().string(containsString("value=\"1500\"")));
        mvc.perform(rateSubmit(RATES, "-1"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Enter a whole amount of zero or more.")))
                .andExpect(content().string(containsString("aria-describedby=\"editor-error-amountAmd\"")))
                .andExpect(content().string(containsString("id=\"editor-error-amountAmd\"")))
                .andExpect(content().string(containsString("value=\"-1\"")));
        mvc.perform(rateSubmit(RATES, "bad"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Enter a valid value.")));
    }

    @Test
    void shouldEnforceRolesCsrfGetSafetyAndConfirmationOnTourDelete() throws Exception {
        String deletePath = TOUR_PATH + "/delete";
        var preview = new DeletePreview(3L, "Valley walk", "alice", "a".repeat(64), List.of(), List.of(TourLanguage.EN));
        when(tours.deletePreview(3L, TourLanguage.EN)).thenReturn(preview);

        // Role enforcement and GET safety
        mvc.perform(get(deletePath).with(anonymous())).andExpect(redirectedUrl("/staff/login"));
        mvc.perform(get(deletePath).with(user("agent"))).andExpect(status().isForbidden());
        mvc.perform(get(deletePath).with(user("disabled"))).andExpect(status().isForbidden());
        mvc.perform(get(deletePath).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(containsString("alice")))
                .andExpect(content().string(containsString("Valley walk")));
        mvc.perform(get(deletePath).with(user("both")).param("lang", "en"))
                .andExpect(status().isOk());
        verify(tours, never()).deleteTemplate(anyLong(), any());

        // Historical unknown creator fallback
        when(tours.deletePreview(3L, TourLanguage.EN))
                .thenReturn(new DeletePreview(3L, "Valley walk", null, "a".repeat(64), List.of(), List.of()));
        mvc.perform(get(deletePath).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Unknown creator (historical record)")));

        // POST role and CSRF checks
        mvc.perform(post(deletePath).with(user("agent")).with(csrf()).param("revision", "a".repeat(64)))
                .andExpect(status().isForbidden());
        mvc.perform(post(deletePath).with(user("editor")).param("revision", "a".repeat(64)))
                .andExpect(status().isForbidden());

        // Missing/blank revision returns 409 with reload prompt
        mvc.perform(submit(deletePath).param("revision", " "))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the confirmation page")));

        // Stale revision returns 409
        doThrow(new CatalogEditException(STALE_EDIT)).when(tours).deleteTemplate(3L, "stale");
        var staleTourDelete = Jsoup.parse(mvc.perform(submit(deletePath).param("revision", "stale"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the confirmation page")))
                .andReturn().getResponse().getContentAsString());
        assertThat(staleTourDelete.select("#editor-domain-error.staff-alert-error[role=alert]")).hasSize(1);
        assertThat(staleTourDelete.select("#editor-domain-error a.btn-secondary[href='" + deletePath + "']")).hasSize(1);

        // Blocked by inquiry returns 409 with withdrawal offer and published translation link
        when(tours.deletePreview(3L, TourLanguage.EN)).thenReturn(
                new DeletePreview(3L, "Valley walk", "alice", "b".repeat(64), List.of("inquiries"), List.of(TourLanguage.EN)));
        doThrow(new CatalogEditException(DELETE_BLOCKED, "inquiries")).when(tours).deleteTemplate(3L, "b".repeat(64));
        mvc.perform(submit(deletePath).param("revision", "b".repeat(64)))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Customer inquiries referencing this record")))
                .andExpect(content().string(containsString("Withdraw")))
                .andExpect(content().string(containsString(TRANSLATION)));

        // Not found returns 404
        doThrow(new CatalogEditException(NOT_FOUND)).when(tours).deleteTemplate(3L, "gone");
        mvc.perform(submit(deletePath).param("revision", "gone"))
                .andExpect(status().isNotFound());

        // Valid confirmation redirects to list
        doNothing().when(tours).deleteTemplate(3L, "c".repeat(64));
        mvc.perform(submit(deletePath).param("revision", "c".repeat(64)))
                .andExpect(redirectedUrl(TOURS));
        verify(tours).deleteTemplate(3L, "c".repeat(64));
    }

    @ParameterizedTest
    @ValueSource(strings = {"hy", "en", "ru"})
    void shouldRenderDeleteConfirmationActionsWithUnifiedStylesInEveryLanguage(String language) throws Exception {
        String deletePath = TOUR_PATH + "/delete";
        when(tours.deletePreview(eq(3L), any())).thenReturn(new DeletePreview(3L, "Valley walk", "alice",
                "a".repeat(64), List.of(), List.of()));

        var deletable = Jsoup.parse(mvc.perform(get(deletePath).with(user("editor")).param("lang", language))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(deletable.select("button.btn-danger[type=submit]")).hasSize(1);
        assertThat(deletable.select("button.btn-primary, button.button-primary")).isEmpty();
        assertThat(deletable.select("a.btn-secondary[href='" + TOUR_PATH + "']")).hasSize(1);
        assertThat(deletable.text()).contains("alice");

        when(tours.deletePreview(eq(3L), any())).thenReturn(new DeletePreview(3L, "Valley walk", "alice",
                "b".repeat(64), List.of("inquiries"), List.of(TourLanguage.HY, TourLanguage.EN, TourLanguage.RU)));
        var blocked = Jsoup.parse(mvc.perform(get(deletePath).with(user("editor")).param("lang", language))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(blocked.select("button.btn-danger, button.btn-primary, button.button-primary")).isEmpty();
        assertThat(blocked.select("a.btn-secondary").eachAttr("href")).containsExactly(
                TOUR_PATH + "/editions/HY", TOUR_PATH + "/editions/EN", TOUR_PATH + "/editions/RU",
                TOUR_PATH);
    }

    @Test
    void shouldConfirmAndHandleErrorsWhenDeletingTag() throws Exception {
        String deletePath = TAG_PATH + "/delete";

        // GET edit page shows delete link for non-pace tag
        mvc.perform(get(TAG_PATH).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(deletePath)));

        // GET edit page for fixed pace tag shows protection notice and hides delete link
        var paceTag = new Tag("relaxed", TagCategory.PACE, "Հանգիստ", "Relaxed", "Спокойный");
        ReflectionTestUtils.setField(paceTag, "id", 8L);
        ReflectionTestUtils.setField(paceTag, "publicId", PACE_TAG_PUBLIC_ID);
        when(queries.tag(PACE_TAG_PUBLIC_ID)).thenReturn(paceTag);
        String pacePath = TAGS + "/" + PACE_TAG_PUBLIC_ID;
        var pacePage = Jsoup.parse(mvc.perform(get(pacePath).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(pacePage.text()).contains("Fixed pace tags cannot be deleted.");
        assertThat(pacePage.select("a[href]").eachAttr("href")).doesNotContain(pacePath + "/delete");
        assertThat(pacePage.select(".staff-workbench-rail")).isEmpty();
        assertThat(pacePage.select("nav:not([aria-label])")).isEmpty();

        // GET confirmation page is side-effect free and shows confirmation form
        mvc.perform(get(deletePath).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Confirm deletion")))
                .andExpect(content().string(containsString("Walking (walk)")))
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(containsString("name=\"revision\"")));
        verify(tags, never()).deleteTag(anyLong(), any());

        // POST role and CSRF checks
        mvc.perform(post(deletePath).with(anonymous()).with(csrf()).param("revision", "a".repeat(64)))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/staff/login"));
        mvc.perform(post(deletePath).with(user("agent")).with(csrf()).param("revision", "a".repeat(64)))
                .andExpect(status().isForbidden());
        mvc.perform(post(deletePath).with(user("editor")).param("revision", "a".repeat(64)))
                .andExpect(status().isForbidden());

        // Fixed pace tag confirmation page and POST are blocked
        when(tags.deletePreview(8L, TourLanguage.EN)).thenReturn(new TagEditorService.TagDeletePreview(
                8L, "relaxed", "Relaxed", true, "p".repeat(64), List.of()));
        mvc.perform(get(pacePath + "/delete").with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Fixed pace tags cannot be deleted.")))
                .andExpect(content().string(not(containsString("Delete permanently"))));
        doThrow(new CatalogEditException(DELETE_BLOCKED, "fixedTag")).when(tags).deleteTag(8L, "p".repeat(64));
        mvc.perform(submit(pacePath + "/delete").param("revision", "p".repeat(64)))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Fixed pace tags cannot be deleted.")));

        // Blocking references display each blocking reference type
        var allDeps = List.of("tourTemplates", "optionMappings", "scoringWeights");
        when(tags.deletePreview(7L, TourLanguage.EN)).thenReturn(new TagEditorService.TagDeletePreview(
                7L, "walk", "Walking", false, "b".repeat(64), allDeps));
        doThrow(new CatalogEditException(DELETE_BLOCKED, allDeps)).when(tags).deleteTag(7L, "b".repeat(64));
        mvc.perform(submit(deletePath).param("revision", "b".repeat(64)))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("This tag cannot be deleted while it is still referenced")))
                .andExpect(content().string(containsString("Tours tagged with this tag")))
                .andExpect(content().string(containsString("Questionnaire option mappings using this tag")))
                .andExpect(content().string(containsString("Questionnaire scoring weights using this tag")));

        // Stale revision returns 409
        when(tags.deletePreview(7L, TourLanguage.EN)).thenReturn(new TagEditorService.TagDeletePreview(
                7L, "walk", "Walking", false, "c".repeat(64), List.of()));
        doThrow(new CatalogEditException(STALE_EDIT)).when(tags).deleteTag(7L, "stale");
        var staleTagDelete = Jsoup.parse(mvc.perform(submit(deletePath).param("revision", "stale"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the confirmation page")))
                .andReturn().getResponse().getContentAsString());
        assertThat(staleTagDelete.select("#editor-domain-error.staff-alert-error[role=alert]")).hasSize(1);
        assertThat(staleTagDelete.select("#editor-domain-error a.btn-secondary[href='" + deletePath + "']")).hasSize(1);

        // Not found returns 404
        doThrow(new CatalogEditException(NOT_FOUND)).when(tags).deleteTag(7L, "gone");
        mvc.perform(submit(deletePath).param("revision", "gone"))
                .andExpect(status().isNotFound());

        // Valid confirmation deletes and redirects to tags list
        doNothing().when(tags).deleteTag(7L, "c".repeat(64));
        mvc.perform(submit(deletePath).param("revision", "c".repeat(64)))
                .andExpect(redirectedUrl(TAGS));
        verify(tags).deleteTag(7L, "c".repeat(64));
    }

    private String formHtml(String path) throws Exception {
        return mvc.perform(get(path).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("name=\"_csrf\"")))
                .andReturn().getResponse().getContentAsString();
    }

    private String revision(String path) throws Exception {
        var match = Pattern.compile("name=\"revision\" value=\"([a-f0-9]+)\"").matcher(formHtml(path));
        assertTrue(match.find(), "Missing form revision");
        return match.group(1);
    }

    private enum EditorAccess {
        ANONYMOUS(null), DISABLED("disabled"), AGENT_ONLY("agent"), EDITOR_ONLY("editor"), DUAL_ROLE("both");

        private final String login;

        EditorAccess(String login) {
            this.login = login;
        }

        RequestPostProcessor principal() {
            return login == null ? anonymous() : user(login);
        }
    }
}
