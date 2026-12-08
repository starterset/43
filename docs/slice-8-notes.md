# Slice 8 notes (decisions for this slice)

## Publishing

- Give each article a stable numeric ID and one required, editor-entered calendar date.
  The ID identifies the article in every language and is its only public key. Use the date
  for display and ordering. Publishing takes effect immediately, regardless of that date.
  An editor can correct the date. Publishing, withdrawing, or republishing keeps it intact.
- Keep at most one translation per article and language (HY, EN, RU). Store its status,
  title, summary, and body. Require the shared date and all three text fields to publish
  or republish. Null, empty, and whitespace-only text, including tabs and line breaks,
  is blank. Drafts may be incomplete. Sibling translations may be incomplete or missing.
- Apply the same checks when saving published copy. Reject a shared edit that clears the date.
- After the [blog rich-text increment](admin-callback-plan.md#9-add-rich-text-for-blog-bodies),
  store and render the body as allowlisted HTML. Sanitize on save and render. Publish only if
  the cleaned body contains visible text. Convert existing plain text to escaped HTML paragraphs,
  preserving line breaks and literal markup. Continue escaping the title and summary.
- Enabled editors may confirm deletion of an article and its translations.

## Status and visibility

- Start each translation in DRAFT. Allow DRAFT → PUBLISHED, PUBLISHED → WITHDRAWN, and
  WITHDRAWN → PUBLISHED. Reject all other transitions, including repeats and actions
  on a missing translation.
- Use the MVC-resolved language, with Armenian as the default. `/blog` lists the linked
  title, summary, and shared date of each PUBLISHED translation in that language. Sort
  by date descending, then numeric ID descending. An empty index returns HTTP 200.
- `/blog/{id}` shows the title, date, and body in the active language. Return HTTP 404
  for an unknown ID or a missing, DRAFT, or WITHDRAWN translation, even if a sibling is
  published. Withdrawing the last published translation hides the article in all three
  languages. Republishing restores the selected translation at the same ID.
- Article pages have no inquiry link. Articles have no service or tour foreign key.
  Inquiry snapshots and replay are outside this slice.

## Staff editing

- List articles with GET `/staff/editor/blog`, open the creation form with GET
  `/staff/editor/blog/new`, and create with POST `/staff/editor/blog`. Under that root,
  use GET and POST at `/{id}` for the shared date and at `/{id}/translations/{language}`
  for copy. Use POST at `/publish` and `/withdraw` beneath the translation URL.
- Require the editor role on every form and action. Editor-only and dual-role accounts
  have access. Authenticated agent-only accounts receive HTTP 403 (ADR 0003).
- Follow Slice 7 for shared edits, translation saves, and status changes. In the write
  transaction, lock the shared article row before reading the values to compare. For a
  shared edit, compare the form's original revision with the current date revision. For
  translation saves and actions, compare the original revision with the current copy and
  status, including whether the translation existed. Only then validate and apply the change.
  On a stale submission, keep the winning change, redisplay the submitted values, and show
  a localized reload prompt. Use the existing revision helper without a version column.

## Acceptance

- For one article, save HY as DRAFT, publish EN, and publish then withdraw RU. Request
  `/blog/{id}` directly in each language. Expect 404 for HY and RU and 200 with the EN
  title and body for EN. Only the EN index contains this article. Also check an unknown
  ID and a missing translation with a published sibling, both returning 404.
- Exercise Armenian by default, explicit EN/RU, and switching languages on the same ID.
  Check index fields, date order, same-date ID order, and empty-index 200. Withdraw the
  last published translation, check all three indexes and detail URLs, then republish at
  the original ID and date.
- Cover each allowed and rejected transition, incomplete siblings, a missing shared date,
  and each required text field on publish, republish, and published save. Exercise null,
  empty, spaces, tabs, and line breaks. Check that rejected edits preserve published copy.
- Upgrade a plain-text body containing literal tags and blank lines and verify that it renders as
  escaped paragraphs. Save formatted HTML and verify that allowed elements survive a round trip,
  unsafe elements are stripped, and markup containing only whitespace cannot publish.
- Exercise editor-only, dual-role, and agent-only access on reads and writes. Race two
  saves from the same form and race a status change against a copy edit. Verify that only
  the winner persists and the stale form retains its input with the reload prompt.
- Use PostgreSQL Testcontainers to verify Flyway migration, unique article/language pairs,
  the required shared date, and preservation of legacy copy during conversion. Verify the
  service rejects visually blank published HTML.

## Assumptions to confirm

- **Article date.** Recommend one editor-entered calendar date shared by all languages.
  It controls display and ordering only. Editors can correct it after publication.
- **Index order.** Recommend newest date first, with the higher numeric ID first on ties.
