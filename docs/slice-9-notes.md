# Slice 9 notes (decisions for this slice)

## Publishing

- Seed two fixed page keys, `about` and `contacts`, in a new Flyway migration. Seed only
  the page identities. Editors supply the copy and the agency's actual contact details.
- Keep at most one translation per page and language (HY, EN, RU). Publish each independently.
  Allow incomplete drafts and sibling translations. Required published text must contain a
  non-whitespace character. Store page copy as plain text. Normalize line endings, split blocks
  at blank lines, escape each paragraph, and preserve line breaks inside it.
- About requires a localized title and two localized text blocks. One describes who curates
  the tours. The other describes how the agency selects and adapts them. Apply the plain-text
  paragraph rule to both blocks.
- Contacts requires a localized title and intro to publish. Localized address and hours are
  optional. Email, phone, Telegram, and WhatsApp are shared across languages. Publication
  requires at least one valid channel and a valid value for every supplied channel.
- Enter a single email address for email, an international number beginning with `+`
  and the country code for phone and WhatsApp, and a username with an optional leading
  `@` for Telegram. Whitespace-only values count as omitted.
- Run the publish checks when saving published copy. When changing shared Contacts fields,
  validate the proposed values against every published Contacts translation before saving.
  Reject the whole edit if it would leave any published translation invalid.

## Status and visibility

- Apply the [Slice 8 translation transitions](slice-8-notes.md#status-and-visibility) to
  each page/language pair. Serve `/about` and `/contacts` in the active MVC language,
  with Armenian as the default. A missing, DRAFT, or WITHDRAWN translation returns HTTP 404
  even if the page is published in another language. There is no language fallback.
- In both the public header and footer, render a page's link only when its active-language
  translation is PUBLISHED. Withdrawing its last published translation hides the page
  everywhere. Republishing restores it at the same route in the selected language.
- Link from Contacts to the direct form at `/callback?lang={lang}`, using `hy`, `en`,
  or `ru`. The visitor can reach the form without a questionnaire, service, or tour.
  Inquiry handling, snapshots, replay, and inquiry migrations are outside this slice.

## Staff editing

- List both pages at GET `/staff/editor/pages`. Editors cannot create or delete pages.
  Under this root, use GET and POST at `/contacts` for shared contact details and at
  `/{key}/translations/{language}` for localized copy. Use POST at `/publish` and
  `/withdraw` beneath the translation URL.
- Apply [ADR 0003](adr/0003-staff-accounts.md) and the [Slice 7 staff editing rules](slice-7-notes.md#staff-editing)
  to every form and action. Follow [Slice 8](slice-8-notes.md#staff-editing) and use the
  existing revision helper. Lock the shared page row before reading and comparing the
  submitted revision. Shared revisions cover contact values. Translation revisions cover
  copy, status, and whether the translation exists. On a stale submission, return HTTP 409
  and redisplay the submitted form with its original revision and a localized reload prompt.

## Acceptance

- Publish About in HY and RU with EN missing. Publish Contacts in EN, leave HY in DRAFT,
  and withdraw RU. Request both routes in each language. Expect About to return 200 in
  HY/RU and 404 in EN, and Contacts to return 200 in EN and 404 in HY/RU. Check the
  corresponding links in both header and footer, including on a request without a language.
  Reverse the published sets and repeat so all six combinations serve their own copy.
- For each page, exercise every allowed and rejected Slice 8 transition, including repeats
  and actions on missing translations. Withdraw its last published translation and check
  all three direct routes and navigation languages while the other page stays visible in
  its published languages. Republish one translation and verify its original route and links.
- On publish, republish, and published save, try null, empty, spaces, tabs, and line breaks
  in each required localized field. Allow incomplete siblings. For Contacts, try all
  channels blank and an invalid supplied value alongside a valid one. Reject a shared
  edit that clears the last usable channel while any language is published. Check that
  rejected edits preserve the public copy and details.
- Render About text with HTML tags and paragraphs separated by blank or whitespace-only
  lines using LF and CRLF. Verify separate paragraphs and literal tags. On Contacts,
  verify the published language's copy, the shared details, and the exact direct callback
  link for each language. Follow it and verify the form language and absent service and tour.
- Exercise editor-only and dual-role access to all staff reads and writes, and HTTP 403
  for authenticated agent-only accounts. Verify guest authentication and CSRF protection
  on writes. Verify neither page can be created or deleted through staff routes.
- Race two translation saves from the same revision, then a copy edit against withdrawal.
  Verify the winner persists and the stale form retains its input with the localized reload
  prompt. Also race publication of the first Contacts translation against clearing its last
  contact value. Whichever commits first, the other operation must fail validation.
- Use PostgreSQL Testcontainers to upgrade through the new Flyway migration. Verify exactly
  the two fixed page keys, initially unpublished in all languages, and no invented contact
  values. Verify the database rejects duplicate page/language pairs and blank required
  published copy while allowing incomplete drafts.
