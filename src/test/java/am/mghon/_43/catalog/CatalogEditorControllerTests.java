package am.mghon._43.catalog;

import am.mghon._43.blog.BlogEditorService;
import am.mghon._43.blog.BlogService;
import am.mghon._43.inquiry.InquiryDetailsRepository;
import am.mghon._43.inquiry.InquiryRepository;
import am.mghon._43.inquiry.InquiryWorkflowRepository;
import am.mghon._43.inquiry.LeadNotificationRepository;
import am.mghon._43.pages.SitePageEditorService;
import am.mghon._43.pages.SitePageService;
import am.mghon._43.questionnaire.QuestionnaireJourneyRepository;
import am.mghon._43.questionnaire.QuestionnaireQuestionRepository;
import am.mghon._43.questionnaire.QuestionnaireScoringWeightRepository;
import am.mghon._43.showcase.ServiceEditorService;
import am.mghon._43.showcase.ServiceShowcaseService;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static am.mghon._43.catalog.CatalogEditException.Code.RATE_OVERLAP;
import static am.mghon._43.catalog.CatalogEditException.Code.REQUIRED_FOR_PUBLICATION;
import static am.mghon._43.catalog.SeasonalRateEditorService.RateValues;
import static am.mghon._43.catalog.TagEditorService.TagLabels;
import static am.mghon._43.catalog.TourEditorService.*;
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
class CatalogEditorControllerTests {
    private static final String TAGS = "/staff/editor/tags";
    private static final String TOURS = "/staff/editor/tours";
    private static final String TRANSLATION = TOURS + "/3/translations/EN";
    private static final String RATES = TOURS + "/3/rates";
    private static final String OPTIONS = TOURS + "/3/options";
    private static final TourOption.Values EXTRA = new TourOption.Values(TourOption.Kind.EXTRA, null,
            "Լճի էքսկուրսիա", "Lake excursion", "Экскурсия к озеру", 7002L);
    private static final TemplateValues TEMPLATE =
            new TemplateValues(new TemplateDetails(TourPace.RELAXED, Set.of(5)), Set.of(7L));

    @Autowired
    MockMvc mvc;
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
    TourTranslationRepository translationRepository;
    @MockitoBean
    RegionRepository regions;
    @MockitoBean
    CountryRepository countries;
    @MockitoBean
    SubregionRepository subregions;
    @MockitoBean
    LegacyRegionMappingRepository legacyRegionMappings;
    @MockitoBean
    QuestionnaireScoringWeightRepository scoringWeights;
    @MockitoBean
    QuestionnaireJourneyRepository journeys;
    @MockitoBean
    QuestionnaireQuestionRepository questions;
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
        return withEachAccount(Stream.of(TAGS, TAGS + "/new", TAGS + "/7", TOURS, TOURS + "/new",
                TOURS + "/3", TRANSLATION, RATES, RATES + "/11", OPTIONS, OPTIONS + "/12"));
    }

    private static Stream<Arguments> editorPostRequests() {
        return withEachAccount(Stream.of(TAGS + "/new", TAGS + "/7", TOURS + "/new", TOURS + "/3",
                TRANSLATION, TRANSLATION + "/publish", TRANSLATION + "/withdraw", RATES,
                RATES + "/11", RATES + "/11/remove", OPTIONS, OPTIONS + "/12", OPTIONS + "/12/remove"));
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

    @BeforeEach
    void setUp() {
        var tag = new Tag("walk", TagCategory.INTEREST, "Քայլք", "Walking", "Прогулки");
        ReflectionTestUtils.setField(tag, "id", 7L);
        when(queries.tags()).thenReturn(List.of(tag));
        when(queries.tagGroups()).thenReturn(List.of(new CatalogEditorQueries.TagGroup(TagCategory.INTEREST, List.of(tag))));
        when(queries.tag(7)).thenReturn(tag);
        when(queries.templates(TourLanguage.HY)).thenReturn(List.of(new CatalogEditorQueries.TemplateRow(3L, "Քայլարշավ")));
        when(queries.template(3)).thenReturn(TEMPLATE);
        var rate = new SeasonalRate(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5)),
                LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 31), 1500L);
        ReflectionTestUtils.setField(rate, "id", 11L);
        when(queries.rates(3)).thenReturn(List.of(rate));
        when(queries.rate(3, 11)).thenReturn(Optional.of(rate));
        var option = new TourOption(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5)), "lake-excursion", EXTRA);
        ReflectionTestUtils.setField(option, "id", 12L);
        when(options.list(3)).thenReturn(List.of(option));
        when(options.find(3, 12)).thenReturn(Optional.of(option));
        when(staffAccounts.findByLogin("editor")).thenReturn(Optional.of(StaffAccountFixtures.editor()));
        when(staffAccounts.findByLogin("agent")).thenReturn(Optional.of(StaffAccountFixtures.agent()));
        when(staffAccounts.findByLogin("both")).thenReturn(Optional.of(StaffAccountFixtures.editorAndAgent()));
        when(staffAccounts.findByLogin("disabled")).thenReturn(Optional.of(StaffAccountFixtures.disabledEditor()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"hy", "en", "ru"})
    void shouldRenderEditorScreensWithoutMissingMessages(String language) throws Exception {
        String root = "/staff/editor";
        when(templateRepository.findById(3L)).thenReturn(Optional.of(
                new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5))));
        for (String path : List.of(TAGS, TAGS + "/new", TAGS + "/7", TOURS, TOURS + "/new", TOURS + "/3",
                TRANSLATION, RATES, RATES + "/11", OPTIONS, OPTIONS + "/12", TOURS + "/3/countries",
                root + "/services", root + "/services/new", root + "/services/3/translations/EN",
                root + "/blog", root + "/blog/new", root + "/blog/3/translations/EN",
                root + "/pages", root + "/pages/about/translations/EN", root + "/pages/contacts/translations/RU",
                root + "/destinations", root + "/destinations/new", root + "/destinations/reconciliation",
                root + "/questionnaire", root + "/questionnaire/questions/0")) {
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
        var copy = new TranslationCopy("Walking", "Summary", "Families", "Picnic", "Trail");
        for (TranslationStatus state : TranslationStatus.values()) {
            when(queries.translation(3, TourLanguage.EN)).thenReturn(Optional.of(new TranslationValues(state, copy)));
            String allowed = state == TranslationStatus.PUBLISHED ? "/withdraw" : "/publish";
            String unavailable = state == TranslationStatus.PUBLISHED ? "/publish" : "/withdraw";
            mvc.perform(get(TRANSLATION).with(user("editor")))
                    .andExpect(content().string(containsString("data-status=\"" + state + "\"")))
                    .andExpect(content().string(containsString("action=\"" + TRANSLATION + allowed + "\"")))
                    .andExpect(content().string(not(containsString("action=\"" + TRANSLATION + unavailable + "\""))));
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

        String path = OPTIONS + "/12";
        doThrow(new CatalogEditException(CatalogEditException.Code.STALE_EDIT))
                .when(options).update(3, 12, EXTRA, update);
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
        String editHtml = formHtml(TAGS + "/7");
        assertTrue(editHtml.contains("Tag name"));
        assertTrue(editHtml.contains("Walking"));
        assertTrue(editHtml.contains("Tag type"));
        assertTrue(editHtml.contains("Tag code"));
        assertTrue(editHtml.contains("Name in Armenian"));
        assertTrue(editHtml.contains("Name in English"));
        assertTrue(editHtml.contains("Name in Russian"));
        mvc.perform(get(TOURS).with(user("both")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(TOURS + "/3")))
                .andExpect(content().string(containsString("Քայլարշավ")));
    }

    @Test
    void shouldCreateAndEditTagLabelsAndRejectBlankOrForgedInputs() throws Exception {
        var newLabels = new TagLabels("Արահետ", "Trail", "Тропа");
        when(tags.createTag("trail", TagCategory.REGION, newLabels)).thenReturn(7L);
        mvc.perform(submit(TAGS + "/new").param("code", "trail").param("category", "REGION")
                        .param("hy", newLabels.hy()).param("en", newLabels.en()).param("ru", newLabels.ru()))
                .andExpect(redirectedUrl(TAGS + "/7"));
        verify(tags).createTag("trail", TagCategory.REGION, newLabels);
        String revision = revision(TAGS + "/7");
        mvc.perform(submit(TAGS + "/7").param("code", "walk").param("category", "INTEREST")
                        .param("revision", revision).param("hy", newLabels.hy()).param("en", newLabels.en())
                        .param("ru", newLabels.ru()))
                .andExpect(redirectedUrl(TAGS + "/7"));
        verify(tags).updateTag(7, TagLabels.from(queries.tag(7)), newLabels);

        // Missing or blank translations must be rejected on create and edit.
        mvc.perform(submit(TAGS + "/new").param("code", "trail").param("category", "REGION"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("This field is required.")));
        mvc.perform(submit(TAGS + "/7").param("code", "walk").param("category", "INTEREST")
                        .param("revision", revision).param("hy", " ").param("en", "Trail").param("ru", ""))
                .andExpect(status().isOk()).andExpect(content().string(containsString("This field is required.")));

        // Forged categories and codes must be rejected on create and edit.
        when(tags.createTag("pace-hack", TagCategory.PACE, newLabels))
                .thenThrow(new CatalogEditException(CatalogEditException.Code.INVALID_VALUE, "category"));
        mvc.perform(submit(TAGS + "/new").param("code", "pace-hack").param("category", "PACE")
                        .param("hy", newLabels.hy()).param("en", newLabels.en()).param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")));
        verify(tags).createTag("pace-hack", TagCategory.PACE, newLabels);
        mvc.perform(submit(TAGS + "/new").param("code", "bogus").param("category", "FORGED")
                        .param("hy", newLabels.hy()).param("en", newLabels.en()).param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Enter a valid value.")));
        mvc.perform(submit(TAGS + "/7").param("code", "walk").param("category", "REGION")
                        .param("revision", revision).param("hy", newLabels.hy()).param("en", newLabels.en())
                        .param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")));
        mvc.perform(submit(TAGS + "/7").param("code", "walk").param("category", "PACE")
                        .param("revision", revision).param("hy", newLabels.hy()).param("en", newLabels.en())
                        .param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")));
        mvc.perform(submit(TAGS + "/7").param("code", "walk").param("category", "FORGED")
                        .param("revision", revision).param("hy", newLabels.hy()).param("en", newLabels.en())
                        .param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Enter a valid value.")));
        mvc.perform(submit(TAGS + "/7").param("code", "hacked").param("category", "INTEREST")
                        .param("revision", revision).param("hy", newLabels.hy()).param("en", newLabels.en())
                        .param("ru", newLabels.ru()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")));

        // Stale-edit conflict behavior remains unchanged and preserves submitted labels.
        mvc.perform(submit(TAGS + "/7").param("code", "walk").param("category", "INTEREST")
                        .param("revision", "stale").param("hy", "Նոր").param("en", "New name").param("ru", "Новое"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Reload the page before trying again.")))
                .andExpect(content().string(containsString("href=\"" + TAGS + "/7\">Reload editor</a>")))
                .andExpect(content().string(containsString("value=\"New name\"")));

        verifyNoMoreInteractions(tags);
    }

    @Test
    void shouldGroupTourTagPickerByTypeExcludePaceAndShowLocalizedNames() throws Exception {
        var interest = new Tag("walk", TagCategory.INTEREST, "Քայլք", "Walking", "Прогулки");
        ReflectionTestUtils.setField(interest, "id", 7L);
        var budget = new Tag("midrange", TagCategory.BUDGET_BAND, "Միջին", "Midrange", "Средний");
        ReflectionTestUtils.setField(budget, "id", 8L);
        when(queries.tagGroups()).thenReturn(List.of(
                new CatalogEditorQueries.TagGroup(TagCategory.INTEREST, List.of(interest)),
                new CatalogEditorQueries.TagGroup(TagCategory.BUDGET_BAND, List.of(budget))));

        String html = mvc.perform(get(TOURS + "/new").with(user("editor")).cookie(new Cookie("language", "en")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(Pattern.compile("<fieldset[^>]*>\\s*<legend[^>]*>Interest</legend>.*?Walking.*?</fieldset>",
                Pattern.DOTALL).matcher(html).find(), "Expected Interest fieldset containing Walking");
        assertTrue(Pattern.compile("<fieldset[^>]*>\\s*<legend[^>]*>Budget range</legend>.*?Midrange.*?</fieldset>",
                Pattern.DOTALL).matcher(html).find(), "Expected Budget range fieldset containing Midrange");
        assertTrue(!html.contains(">Pace</legend>") && !html.contains("name=\"tagIds\" value=\"9\""),
                "Pace must not appear in the tour tag picker");

        String ruHtml = mvc.perform(get(TOURS + "/3").with(user("editor")).cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(ruHtml.contains("Прогулки") && ruHtml.contains("Средний"));
    }

    @Test
    void shouldSaveTemplateFieldsAndTagsTogetherAndRejectInvalidMonthsOrForgedTags() throws Exception {
        formHtml(TOURS + "/new");
        var values = new TemplateValues(new TemplateDetails(TourPace.ACTIVE, Set.of(5, 6)), Set.of(7L));
        when(tours.createTemplate(values.details(), values.tagIds())).thenReturn(3L);
        mvc.perform(submit(TOURS + "/new").param("pace", "ACTIVE").param("suitableMonths", "5", "6")
                        .param("tagIds", "7"))
                .andExpect(redirectedUrl(TOURS + "/3"));
        mvc.perform(submit(TOURS + "/3").param("revision", revision(TOURS + "/3"))
                        .param("pace", "ACTIVE").param("suitableMonths", "5", "6").param("tagIds", "7"))
                .andExpect(redirectedUrl(TOURS + "/3"));
        verify(tours).updateTemplate(3, TEMPLATE, values);
        mvc.perform(submit(TOURS + "/new").param("suitableMonths", "13"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Choose a valid option.")));

        var forgedValues = new TemplateValues(new TemplateDetails(TourPace.RELAXED, Set.of(5)), Set.of(999L));
        when(tours.createTemplate(forgedValues.details(), forgedValues.tagIds()))
                .thenThrow(new CatalogEditException(CatalogEditException.Code.INVALID_VALUE, "tagIds"));
        mvc.perform(submit(TOURS + "/new").param("pace", "RELAXED").param("suitableMonths", "5")
                        .param("tagIds", "999"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Check the values for the following fields.")))
                .andExpect(content().string(containsString("Assigned tags")));
    }

    @Test
    void shouldSavePartialTranslationAndRejectStaleEdits() throws Exception {
        String revision = revision(TRANSLATION);
        mvc.perform(submit(TRANSLATION).param("revision", revision).param("title", "Walking tour"))
                .andExpect(redirectedUrl(TRANSLATION));
        verify(tours).saveTranslation(3, TourLanguage.EN, Optional.empty(),
                new TranslationCopy("Walking tour", "", "", "", ""));
        mvc.perform(submit(TRANSLATION).param("revision", "old").param("title", "Unsaved copy"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Reload the page")))
                .andExpect(content().string(containsString("Unsaved copy")));
        mvc.perform(submit(TRANSLATION).param("title", "No revision"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Reload the page")));
        verifyNoMoreInteractions(tours);
    }

    @Test
    void shouldRenderMissingPublicationFieldsAndAllowPublishAndWithdraw() throws Exception {
        var draft = new TranslationValues(TranslationStatus.DRAFT, new TranslationCopy("Walking", "", "", "", ""));
        when(queries.translation(3, TourLanguage.EN)).thenReturn(Optional.of(draft));
        when(tours.publishTranslation(3, TourLanguage.EN, draft)).thenThrow(
                new CatalogEditException(REQUIRED_FOR_PUBLICATION, "summary", "countries"));
        mvc.perform(submit(TRANSLATION + "/publish").param("revision", revision(TRANSLATION)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Complete these fields")))
                .andExpect(content().string(containsString("Countries")));
        var copy = new TranslationCopy("Walking", "Summary", "Families", "Picnic", "Trail");
        var complete = new TranslationValues(TranslationStatus.DRAFT, copy);
        when(queries.translation(3, TourLanguage.EN)).thenReturn(Optional.of(complete));
        mvc.perform(submit(TRANSLATION + "/publish").param("revision", revision(TRANSLATION)))
                .andExpect(redirectedUrl(TRANSLATION));
        verify(tours).publishTranslation(3, TourLanguage.EN, complete);
        var published = new TranslationValues(TranslationStatus.PUBLISHED, copy);
        when(queries.translation(3, TourLanguage.EN)).thenReturn(Optional.of(published));
        mvc.perform(submit(TRANSLATION + "/withdraw").param("revision", revision(TRANSLATION)))
                .andExpect(redirectedUrl(TRANSLATION));
        verify(tours).withdrawTranslation(3, TourLanguage.EN, published);
    }

    @Test
    void shouldAddEditAndRemoveSeasonalRate() throws Exception {
        var original = new RateValues(LocalDate.parse("2027-05-01"), LocalDate.parse("2027-05-31"), 1500L);
        var row = new SeasonalRate(new TourTemplate(TourPace.ACTIVE, Set.of(), Set.of()),
                original.startDate(), original.endDate(), original.amountAmd());
        ReflectionTestUtils.setField(row, "id", 11L);
        when(queries.rates(3)).thenReturn(List.of(row));
        when(queries.rate(3, 11)).thenReturn(Optional.of(row));
        formHtml(RATES);
        mvc.perform(rateSubmit(RATES, "1500")).andExpect(redirectedUrl(RATES));
        verify(rates).createRate(3, original);
        String revision = revision(RATES + "/11");
        mvc.perform(rateSubmit(RATES + "/11", "1900").param("revision", revision))
                .andExpect(redirectedUrl(RATES));
        verify(rates).updateRate(3, 11, original, new RateValues(original.startDate(), original.endDate(), 1900L));
        mvc.perform(submit(RATES + "/11/remove").param("revision", revision)).andExpect(redirectedUrl(RATES));
        verify(rates).deleteRate(3, 11, original);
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
                .andExpect(content().string(containsString("aria-describedby=\"editor-error-amountAmd\"")));
        mvc.perform(rateSubmit(RATES, "bad"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Enter a valid value.")));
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
