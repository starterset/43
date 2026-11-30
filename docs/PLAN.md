# Delivery slices

Each slice delivers a working user or staff journey. Changes to persistence include a Flyway migration, JPA mapping, and PostgreSQL integration coverage. Carry behavior through the service, MVC controller, and rendered template. For every Java change, run `bash ./gradlew testClasses test check` with `JAVA_HOME` set to JDK 25.

## 1. Foundation

Use the existing application entry point. Configure PostgreSQL and Flyway, staff accounts and roles, Thymeleaf, HTMX, compiled Tailwind assets, and HY/EN/RU message bundles. Deliver a localized home page and protected staff landing page.

Obtain approval for the missing Gradle dependencies for Flyway with PostgreSQL support, Thymeleaf, Bean Validation, and PostgreSQL Testcontainers with JUnit Jupiter. Use the existing MVC test support. Package HTMX and the compiled Tailwind stylesheet as local static assets. Implement the staff schema and restricted operator command in [ADR 0003](adr/0003-staff-accounts.md).

**Done when.** A clean PostgreSQL container migrates and boots. The home page defaults to Armenian, the language switch works, and both local assets load. Test provisioning, password reset, and access for anonymous, disabled, editor-only, agent-only, and dual-role users against the ADR’s permission rules.

## 2. Callback request · depends on 1

**Open before this slice**

- [ ] Define the form submission key, its lifetime and unique constraint, and the response to a replay or changed payload. Test concurrent retries produce one inquiry and one Lead Notification.
- [ ] Map queue, claim, contacted, booked, and declined transitions to permitted actors. Specify the atomic claim and the response to the losing agent.
- [ ] Specify required formats for email, Telegram, WhatsApp, and international phone. Test that only the selected method is validated and retained with its consent time and notice version.
- [ ] Define inquiry relationships and constraints for contact, consent, assigned staff, notification, and snapshot. Allow destination-only submissions and plan the optional Tour Template reference for slice 3.
- [ ] Specify the version field and JSONB fields for a direct Inquiry Snapshot, including which questionnaire fields are absent.
- [ ] Define delivery states, retry delays, attempt limit, and terminal failure handling independently of inquiry status.
- [ ] Define cleanup eligibility from the booked or declined closure timestamp. Test just before and at 90 days, deletion of related data, and retention of open inquiries.

Deliver the direct destination inquiry before catalog data exists. Add inquiry, consent, and notification storage, the public form and confirmation, agent queue and detail views, claim and closure actions, mail retry, and retention cleanup. Commit the inquiry and pending notification together.

**Done when.** Test all four contact methods, exact dates and month-only requests, missing consent, duplicate submission, concurrent claims, mail failure and retry, and deletion at the 90-day boundary. A traveler can submit while mail is unavailable.

## 3. Tour catalog · depends on 2

**Open before this slice**

- [ ] Use exact-date gaps and partial or split calendar months as “Request a quote” fixtures. Test that inquiry stays available and that date and month boundaries are independent of the server time zone.
- [ ] Apply active-language publication to catalog lists and direct URLs. Test omission from lists and HTTP 404 for an unavailable translation.
- [ ] Identify the test fixtures needed for catalog development and agree on editorial sign-off for the 12 specialist-supplied launch tours after admin entry in slice 4.

Add curated templates, translations, tags, season suitability, and seasonal rates. Deliver catalog and detail pages with a package-linked version of the direct inquiry. Use test fixtures until staff author the launch collection.

**Done when.** Tests cover language visibility, rate boundaries, month-only and missing rates, and a package inquiry that retains the package and estimate shown.

## 4. Admin for tours and tags · depends on 3

**Open before this slice**

- [ ] List the required template fields, tag data, and localized fields for publishing a translation, allowing for dates with no applicable Seasonal Rate.
- [ ] Apply one public URL rule across localized content. Serve the published translation in the requested language and return HTTP 404 for missing, draft, or withdrawn translations. Cover withdrawal of one language while another stays published.

Deliver editor forms and publishing services for templates, tags, translations, seasons, and prices. Specialists can now enter and review the 12 launch tours through admin.

**Done when.** An editor can create a tagged tour, publish one translation, update its rates, and withdraw it. Tests reject overlapping rates and agent-only access to editing.

## 5. Questionnaire and recommendations · depends on 4

**Open before this slice**

- [ ] Complete the normalized dot-product definition in [ADR 0002](adr/0002-personalization-scoring-and-pricing.md) with a worked score, score range, missing configured weights, and zero-vector handling. Test eligible templates that all score zero and a mix where only one scores above zero.
- [ ] Specify region-filter examples and how budget bands contribute to fit, including unknown prices and band boundaries.
- [ ] Define the first event that counts a start, a completion, or a zero-match completion. Specify how revisions, reloads, and the Opaque Completion Identifier affect counting and later conversion.

Add localized questions, answer-to-profile mappings, and configurable scoring weights. Deliver editor controls and the mobile questionnaire through to private Level A results. Filter by publication language and requested region, then rank positive matches by weighted preference fit. Derive reasons from contributing matches and use a stable tie-breaker.

**Done when.** Fixed profiles produce reproducible rankings and explanations. Tests cover changed weights, tied scores, fewer than three matches, zero matches, and answer revisions. Count starts, completions, and zero-match outcomes once per journey.

## 6. Result page to inquiry · depends on 2 and 5

**Open before this slice**

- [ ] Specify per-person AMD precision and rounding order. Test a base rate with multiple deltas, the zero floor in ADR 0002, removal of a choice, and an unknown base rate.
- [ ] Extend the versioned Inquiry Snapshot with displayed Level A results and the chosen Level B itinerary, labels, deltas, and estimate. Test submission after an editorial change and rendering of earlier snapshot versions.
- [ ] Test that multiple inquiries from one completion count as one conversion in its original cohort, including a zero-match referral. Exclude direct inquiries from this measure.

Level A: carry the displayed result into the inquiry and show its immutable snapshot to the agent. Level B: add template-specific substitutions, extras, editor-managed price adjustments, and server-side recalculation. Include the traveler’s final choices in the same snapshot.

**Done when.** Test the full journey from answers to agent view. Editing a tour or weight after results are displayed cannot silently change the submitted snapshot. Adding and removing an option updates the itinerary and estimate correctly. An unpriced itinerary can still be submitted. Count conversion once per completed questionnaire.

## 7. Services · depends on 4 and 6

**Open before this slice**

- [ ] Apply the per-translation publication rule to service lists and detail URLs. Specify how the inquiry link preserves the selected service and language.

Add localized service records, editor controls, public showcase and detail pages, and inquiry links.

**Done when.** An editor publishes a service in one language and a visitor reaches the inquiry from it.

## 8. Blog · depends on 4 and 6

**Open before this slice**

- [ ] Add direct-URL test cases for HTTP 404 on draft and withdrawn article translations while a published sibling translation remains accessible.

Add localized articles, editorial forms, publication state, public index, and article pages.

**Done when.** Published articles appear in the correct language. Draft and withdrawn translations are inaccessible by direct URL.

## 9. About and Contacts · depends on 2, 4, and 6

**Open before this slice**

- [ ] Test independent publication by page and language for Armenian, English, and Russian. Request a missing translation directly and verify HTTP 404 even when another language is published.

Deliver editable localized pages for the curation team and agency contact details. Connect Contacts to the direct request form.

**Done when.** Editors can publish each page independently. Visitors can find the curation approach and reach an agent in each launch language.

## Launch verification

Review all 12 tours with agency specialists. Exercise one direct request and one personalized request through agent follow-up. Verify metric counts, retention cleanup, notification retries, and backup restoration in the selected Armenia-hosted environment.
