# Frontend verification

## Recorded frontend test failures

Baseline release verification ran 787 tests and reported nine failures open for the redesign: public shell and language
markup in `ApplicationTests` and `SitePageControllerTests` (2), refresh-token and form markup in
`InquiryIntegrationTests` (6), and traveler-count markup in `QuestionnaireControllerTests` (1). A separate check run
excluding tests passed. The intermittent journey timestamp case passed in that run of the tests.

At revision `8489a16`, the JDK 25 run executed 834 tests. The nine historical frontend failures did not recur, and the
journey timestamp tests passed. The sole failure was the delivery-plan assertion because the temporary checkout omitted
`docs/PLAN.md`. The assertion passed on a focused rerun with the updated plan present. The separate Gradle
`check -x test` run passed.

## Frontend prerequisite evidence

At application revision `8489a16`, the JDK 25 test run and focused rerun established the
[automated baseline](#recorded-frontend-test-failures). The checks below passed in M0. The remaining browser
checks from that run are recorded in the rendered evidence below.

| Slice | Verified in M0                                                                                                   | Acceptance evidence pending in M0                                   |
|-------|------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------|
| F1    | Pinned Tailwind builds matched each other and the checked-in stylesheet. Message bundle tests passed.            | Rendered typography, control labels, linked errors and focus        |
| F2    | Application, site page and staff integration shell tests passed.                                                 | Rendered shell, language links, anchor behavior and role navigation |
| F3    | Questionnaire controller and concurrency tests passed, including Home entry, resume and no starts from browsing. | Rendered homepage and standalone matcher flows                      |
| F4    | Catalog persistence and editor tests passed, including the false default and role-gated toggling.                | Rendered featured-tour acceptance checks                            |
| F5    | Service and blog controller tests passed, including localized preview order and empty states.                    | Rendered homepage sections and index navigation                     |

## Rendered frontend prerequisite evidence

On 2026-12-20, Chromium 160 exercised application revision `bd89d52` built with JDK 25.0.4 using the pinned Gradle
wrapper (`bash ./gradlew --offline bootJar`). The app ran against a disposable PostgreSQL 16.16 database with Flyway V1.
The first
browser pass used the clean baseline. The seeded pass used the committed fictional fixtures via
`tools/dev-seed/seed.py plan` and `apply` and temporary editor, agent and dual-role accounts.

| Slice | Rendered checks                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
|-------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| F1    | Checked the self-hosted display and body fonts, including Armenian and Cyrillic fallbacks and italic hero emphasis. Checked persistent login labels, visible input focus and linked localized login errors in HY, EN and RU. The matcher validation error linked to and focused the invalid choice. Two Tailwind 4.3.5 builds matched the checked-in CSS byte for byte.                                                                                                                                                                                                                                                                    |
| F2    | Checked the sticky shell, localized 404s, keyboard skip link, and section anchor position in HY, EN and RU. Home reflowed at 320, 390, 820 and 1440 CSS px and at 320 px with a 200% root font size. The compact Russian menu navigated with JavaScript disabled and reduced motion enabled. The empty baseline hid About and Contacts, and the seeded homepage linked to published translations in each locale. Withdrawing English About hid that footer link and language option while Armenian About stayed available. Checked anonymous navigation and the workspace link and account identity for editor, agent and dual-role staff. |
| F3    | Verified the unavailable matcher links in all three languages. On the seeded English homepage, a missing CSRF token returned 403 and invalid input showed a linked error. PostgreSQL recorded zero starts from browsing and invalid input, one from the first valid answer, and still one after Back and resubmission. Verified resume, retained answers, optional skip, the reset prompt after reordering questions in the editor, and first-step submission from the standalone matcher without JavaScript.                                                                                                                              |
| F4    | The empty baseline showed no fallback picks and kept the catalog link. On seeded Home, the All counts were 8 in HY and EN and 7 in RU, including the multi-country tour once. Verified localized title order, eligibility by active language, the six-card cap, and interest filtering before the cap. Checked the shared editor checkbox, the PostgreSQL false default, agent denial for GET and a CSRF-valid POST, and exclusion of a simulated legacy published tour without a country. Withdrawing English removed its card and detail while preserving the Armenian detail. Republication restored the English detail.                |
| F5    | Checked the three How It Works steps and localized empty previews with index links. After seeding, checked that each locale showed the first three entries in each published index's order with summaries, blog dates and working localized detail links.                                                                                                                                                                                                                                                                                                                                                                                  |

The pinned `bash ./gradlew --offline test check` run on the same revision completed 834 tests with zero failures,
zero errors and 0 skipped. The historical frontend failures in
the [contract](#recorded-frontend-test-failures)
did not recur.

F1–F5 passed the rendered prerequisite checks for M1 at this revision.
