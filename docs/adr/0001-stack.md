# ADR 0001 — Server-rendered application and curated recommendations

**Status.** Accepted for planning.

The build declares Java 25, Spring Boot 4.2.0, and Gradle wrapper 9.9.2. The
application entry point exists. Spring MVC, Spring Data JPA, the PostgreSQL
driver, Spring Security, and Spring Mail are declared. Use Spring Boot
4.2-compatible dependencies and test APIs. Obtain explicit project approval
before adding missing Gradle dependencies.

| Decision | Rationale |
|---|---|
| Spring MVC, Thymeleaf, HTMX, and compiled Tailwind | Server-rendered pages fit the catalog, editorial pages, and mobile questionnaire. Standard forms support the full journey. HTMX refreshes questionnaire steps and itinerary estimates using the same server-side rules. Serve compiled assets locally. |
| PostgreSQL, Flyway, and Spring Data JPA | Relational constraints protect tours, translations, rates, and editorial relationships. Flyway versions the schema. Save the displayed profile, recommendations, itinerary, and estimate as an immutable inquiry snapshot for agents. |
| Deterministic recommendations and pricing | Editors maintain answer mappings, template tags, and scoring weights. Level A scores eligible templates by weighted preference fit and explains the contributing matches. Level B applies editor-defined per-person AMD adjustments for template-specific substitutions and extras. |
| Message bundles and localized database content | Bundles hold interface labels and validation messages. Database translations hold staff-authored content and per-language publication state so editors can publish without an application release. |
| Spring Security and Spring Mail | Use authenticated staff sessions, CSRF protection, and editor and agent roles. Persist notification work with each inquiry and retry delivery independently. Email contains a link that requires authentication. Traveler details stay in the agent workspace. |
| JUnit Platform and PostgreSQL Testcontainers | Use unit tests for scoring and pricing, MVC tests for forms, locales, and roles, and PostgreSQL integration tests for migrations, transactions, snapshots, and retention. |
| Armenia hosting and first-party measurement | Keep the application, database, and backups in Armenia. Attribute inquiries with an opaque questionnaire completion identifier. Keep contact details and individual answers out of metric labels. |

Select the Armenian hosting provider and shared-inbox mail service before
deployment. Agency specialists supply launch tours, translations, and initial
scoring weights for editorial review.
