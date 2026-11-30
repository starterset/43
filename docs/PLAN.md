# Delivery slices

Each slice delivers a working user or staff journey. Changes to persistence include a Flyway migration, JPA mapping, and PostgreSQL integration coverage. Carry behavior through the service, MVC controller, and rendered template. For every Java change, run `bash ./gradlew testClasses test check` with `JAVA_HOME` set to JDK 25.

## 1. Foundation

Use the existing application entry point. Configure PostgreSQL and Flyway, staff accounts and roles, Thymeleaf, HTMX, compiled Tailwind assets, and HY/EN/RU message bundles. Deliver a localized home page and protected staff landing page.

**Done when.** A clean PostgreSQL container migrates and boots. The home page defaults to Armenian, the language switch works, and security tests cover anonymous, editor, agent, and dual-role access.

## 2. Callback request · depends on 1

Deliver the direct destination inquiry before catalog data exists. Add inquiry, consent, and notification storage, the public form and confirmation, agent queue and detail views, claim and closure actions, mail retry, and retention cleanup. Commit the inquiry and pending notification together.

**Done when.** Test all four contact methods, exact dates and month-only requests, missing consent, duplicate submission, concurrent claims, mail failure and retry, and deletion at the 90-day boundary. A traveler can submit while mail is unavailable.

## 3. Tour catalog · depends on 2

Add curated templates, translations, tags, season suitability, and seasonal rates. Deliver catalog and detail pages with a package-linked version of the direct inquiry. Use test fixtures until staff author the launch collection.

**Done when.** Tests cover language visibility, rate boundaries, month-only and missing rates, and a package inquiry that retains the package and estimate shown.

## 4. Admin for tours and tags · depends on 3

Deliver editor forms and publishing services for templates, tags, translations, seasons, and prices. Specialists can now enter and review the 12 launch tours through admin.

**Done when.** An editor can create a tagged tour, publish one translation, update its rates, and withdraw it. Tests reject overlapping rates and agent-only access to editing.

## 5. Questionnaire and recommendations · depends on 4

Add localized questions, answer-to-profile mappings, and configurable scoring weights. Deliver editor controls and the mobile questionnaire through to private Level A results. Filter by publication language and requested region, then rank positive matches by weighted preference fit. Derive reasons from contributing matches and use a stable tie-breaker.

**Done when.** Fixed profiles produce reproducible rankings and explanations. Tests cover changed weights, tied scores, fewer than three matches, zero matches, and answer revisions. Count starts, completions, and zero-match outcomes once per journey.

## 6. Result page to inquiry · depends on 2 and 5

Level A: carry the displayed result into the inquiry and show its immutable snapshot to the agent. Level B: add template-specific substitutions, extras, editor-managed price adjustments, and server-side recalculation. Include the traveler’s final choices in the same snapshot.

**Done when.** Test the full journey from answers to agent view. Editing a tour or weight after results are displayed cannot silently change the submitted snapshot. Adding and removing an option updates the itinerary and estimate correctly. An unpriced itinerary can still be submitted. Count conversion once per completed questionnaire.

## 7. Services · depends on 4 and 6

Add localized service records, editor controls, public showcase and detail pages, and inquiry links.

**Done when.** An editor publishes a service in one language and a visitor reaches the inquiry from it.

## 8. Blog · depends on 4 and 6

Add localized articles, editorial forms, publication state, public index, and article pages.

**Done when.** Published articles appear in the correct language. Draft and withdrawn translations are inaccessible by direct URL.

## 9. About and Contacts · depends on 2, 4, and 6

Deliver editable localized pages for the curation team and agency contact details. Connect Contacts to the direct request form.

**Done when.** Editors can publish each page independently. Visitors can find the curation approach and reach an agent in each launch language.

## Launch verification

Review all 12 tours with agency specialists. Exercise one direct request and one personalized request through agent follow-up. Verify metric counts, retention cleanup, notification retries, and backup restoration in the selected Armenia-hosted environment.
