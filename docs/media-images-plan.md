# Cover and inline images for articles, services and tours

**Design complete, implementation pending.** The [contract](CONTRACT.md) and
[active frontend redesign](frontend/README.md) remain in force until M0 records these decisions.
Deliver one slice at a time. Validate the performance and deployment assumptions before launch.

## Decisions

Store shared image bytes in PostgreSQL with Spring Data JPA. Generate optimized variants on upload and
serve them through the application behind the site CDN. Keep the application, database and backups in
Armenia under [ADR 0001](adr/0001-stack.md). No ADR change, new dependency, bucket or presigned upload
is planned.

| Area        | Decision                                                                         | Reason                                                           |
|-------------|----------------------------------------------------------------------------------|------------------------------------------------------------------|
| Encoding    | Accept JPEG and PNG, deliver JPEG, defer WebP and AVIF                           | Uses the JDK 25 codecs                                           |
| Variants    | Generate three cover sizes and two inline sizes                                  | Use the same DETAIL crop on every public card and detail page    |
| Limits      | 5 MiB per file, 8192 px per side, 24 million pixels across all editorial uploads | Accept camera photos while bounding processing                   |
| Publication | Optional covers, localized alt text required for published inline images         | Preserve existing publication rules and accessible illustrations |
| Caching     | Content hashes with mandatory revalidation                                       | Withdrawn content stops being served on the next request         |

**Approved development exception.** Because development databases are still disposable, M1 may extend
`V1__baseline.sql` in place for the media schema. This is a one-time exception to the versioned migration
rule in `AGENTS.md`. Subsequent schema changes require new versioned migrations.

Use current assets and the [frontend guide](frontend/README.md) as the measurement baseline.
Validate the dimensions and byte caps with real photographs.

## Data and storage

The existing `DestinationCover` embeds one bounded image on a destination. Use four shared tables for the
new media so ordering, variants and translations follow the same rules across all three features.

| Table                   | Fields                                                                                                                                |
|-------------------------|---------------------------------------------------------------------------------------------------------------------------------------|
| `media_image`           | Numeric ID, owner foreign keys, COVER or BODY role, display order, upload byte count, source SHA-256, created and modified timestamps |
| `media_variant`         | Image FK, variant kind, JPEG quality setting, modification timestamp and FK to a payload belonging to the same image                  |
| `media_variant_payload` | Numeric ID, image FK, content type, width, height, byte count, SHA-256 and PostgreSQL `bytea`                                         |
| `media_translation`     | Image FK, HY/EN/RU language, plain alt text up to 250 characters and optional plain caption up to 500 characters                      |

- Require exactly one of `blog_article_id`, `service_template_id`, `tour_template_id` or `country_id`.
  Derive the owner type and ID in Java. Real FKs enforce integrity and cascade deletion. Country ownership
  is reserved for tour fallback cover derivatives. Keep the existing destination tiles and routes.
- Use partial unique indexes for one cover per owner, unique image/variant and image/language pairs,
  and constraints for roles, order, dimensions, content types and byte lengths. Preserve the structural seeds.
- Use JPA `byte[]` with defensive copies. Query metadata in batches for cards, revisions and validators.
  Read bytes only for the requested variant. Use derived queries or parameterized JPQL and keep SQL in Flyway.
- **Original retention (approved, option A).** For article, service and tour uploads, retain only the
  generated delivery variants and metadata. Discard the source after processing. Keep no separate master.

**Variant reuse (approved, option B).** Within one image, share a single payload only when both
dimensions and encoded bytes match exactly. Preserve each variant kind, URL and lookup independently.
Keep different encodings separate even at identical dimensions. On replacement remove obsolete
payloads only after their last reference is gone. Cascade payload deletion with the image.

Keep byte access behind one `MediaStorage` interface with `store(MediaVariantData)`,
`read(long imageId, MediaVariantKind kind)` returning an optional variant, and `delete(long imageId)`.
Use `PostgresMediaStorage` initially. Centralize public and preview URL construction in `MediaUrls`.
Keep eligibility, metadata and ownership in `MediaService`. A later bucket migration can preserve IDs,
tokens and localized copy while changing storage and URL generation. Defer provider-specific migration
and deletion reconciliation to that project.

## Uploads and variants

### Automatic resizing

Use one shared validation and downsampling function in `ImageUpload` for article, service and tour
covers and BODY images, plus region and country covers. Apply it to creation, crop guides, previews,
confirmation and replacement. Accept JPEG and PNG originals up to **5 MiB per file, 8192 px on
either side and 24,000,000 pixels total**. Check all three limits before full decoding. Show the
same limits and automatic resizing guidance in HY, EN and RU.

Read dimensions and orientation first. Resolve minimums and crop coordinates in the upright original.
For full images above 12 million pixels, use Java ImageIO source subsampling to read every other
row and column. This threshold controls decode cost. For a selected crop, map the rectangle back
to the encoded orientation and decode the source region at sufficient resolution for DETAIL.
Apply the same subsampling rule to regions over 12 million pixels. Keep all decoding inside the
shared processing slots, including destination uploads. Use original bytes for upload size and digest.

Store region and country grid tiles at up to 640 px on the longest side and 512 KiB per tile.
Keep JPEG or PNG tile encoding. Generate country fallback variants from the original before discarding
it. Use existing storage and codecs. Apply these rules on future uploads without reprocessing saved images.

### Request limits and validation

**Multipart request limit (approved, option B).** Default the configurable overall multipart request
limit to 30 MiB, including files, form fields and multipart overhead. Five 5 MiB images leave 5 MiB
for translation content and overhead. Changing the request limit does not relax the strict 5 MiB
per-image cap or the five-file BODY batch maximum.

**Oversized uploads (approved, option A).** Within the overall request limit, reject each file over
5 MiB before decoding, report a localized error for that file and continue processing valid files.
Configure multipart parsing so a single file exceeding 5 MiB does not abort an otherwise permitted
batch. If the overall request exceeds its limit, return HTTP 413 with a localized explanation and
save nothing from that request.

Check bounded input length, JPEG and PNG signatures, dimensions and pixel count before full decoding.
Check JPEG completeness, PNG chunk checksums and decoder warnings. Reject malformed, unsupported or
oversized files regardless of extension or declared MIME type. Normalize
all eight EXIF orientations, including mirrored cases, before cropping. Treat absent orientation as
upright. Reject invalid orientation metadata and animated images. Strip metadata from generated files.
Perform decoding and encoding outside the parent lock and database transaction. Load metadata and
the requested payload using the same image, variant and hash so concurrent replacement cannot serve
new bytes under an old URL. Recheck eligibility if a payload disappears during delivery.

**Processing concurrency (approved, option B).** Default to two images processing concurrently per
application instance. Make the limit configurable and share it across upload requests. Keep each batch
sequential. Release processing slots on success and failure.

**Waiting queue (approved, option B).** Before decoding, allow up to five additional images per
instance to wait for a processing slot for up to 15 seconds each. Configure queue capacity and wait
timeout independently. Reject immediately if the queue is full. Remove expired work so it cannot
start later. On either failure, return HTTP 503 with `Retry-After` and localized retry guidance.
Preserve all unsaved editor input, including pending captions and conflict choices. Prompt for file
reselection where required by the browser.

**Retry delay (approved, option B).** Send `Retry-After: 15` by default on both queue rejection and
timeout. Configure this fixed delay in seconds independently of the queue timeout. Use the same delay
on repeated failures. Never retry automatically.

**PNG transparency (approved, option A).** For article, service and tour covers and inline images,
composite fully and partially transparent pixels onto opaque white before resizing and JPEG encoding.
On upload or replacement, show the resulting image before saving, including the selected crop for
covers. Use the same white background for preview and delivery. Without JavaScript, render the preview
on the server. Let editors cancel without changing stored media. Use the existing replacement review
for this preview when applicable.

**Minimum resolution (approved, option C).** For new and replacement article, service and tour uploads,
require at least 1280 × 720 px inside the selected cover crop and at least 640 px of source width for
inline images. Measure after orientation normalization, before variant generation. Accept the exact
thresholds. Reject smaller inputs with localized errors. Smaller destination photos can still supply grid tiles.

Generate all variants synchronously at upload. Avoid resizing on a public request. Use the editor's 16:9
crop for article, service and tour covers. Keep centered crops for country derivatives and preserve
inline aspect ratios. Never enlarge small sources. Record actual output dimensions.

**JPEG compression (approved, option B).** At the initial fitted dimensions, try JPEG qualities
85, 80, 75 and 70 in order. Stop as soon as the variant fits its byte cap. If all four attempts fail,
allow only the three resize attempts below at quality 70, for a maximum of seven encodes per variant.
Encode each attempt from the normalized source or selected crop.
Never exceed the byte cap or go below quality 70. The upload minimums apply before encoding.

**Resize floor (approved, option B).** At quality 70, try 90%, 80% and finally 70% of the variant's
initial fitted dimensions, preserving aspect ratio and framing. Calculate each step from the initial
size, never from the previous attempt. Stop at the first fit. For example, SMALL at 320 × 180 px
steps through 288 × 162, 256 × 144 and 224 × 126 px. If any required variant still exceeds its cap
at 70% size, reject that image with a localized explanation and persist no variants for it.
Show the final crop in the editor.

**Resize rounding (approved, option B).** At each resize step, multiply the initial fitted width and
height independently by the target percentage. Round each result to the nearest whole pixel, with
halves rounded up, and clamp each dimension to at least one pixel.

| Variant      | Maximum dimensions     | Byte cap | Use                                       |
|--------------|------------------------|----------|-------------------------------------------|
| SMALL        | 320 × 180              | 12 KiB   | Generated cover thumbnail                 |
| CARD         | 640 × 360              | 48 KiB   | Generated intermediate cover              |
| DETAIL       | 1280 × 720             | 180 KiB  | Public covers including country fallbacks |
| INLINE_SMALL | Fit within 640 × 800   | 60 KiB   | Narrow reading layouts                    |
| INLINE       | Fit within 1280 × 1600 | 200 KiB  | Wide or high-density reading layouts      |

[Java 25 ImageIO](https://docs.oracle.com/en/java/javase/25/docs/api/java.desktop/javax/imageio/package-summary.html)
provides JPEG and PNG readers and writers. WebP or AVIF generation would require an approved additional
codec, native encoder or transformation service. Reconsider after measuring quality and transfer.

## Public delivery and CDN

```text
GET|HEAD /media/{imageId}/{variant}/{sha256}.jpg
GET|HEAD /staff/editor/media/{imageId}/{variant}
```

The public URL is language-independent. Page eligibility remains specific to the active language, with
no fallback. Validate the image, variant, hash and publication rules before serving bytes or returning 304.

| Owner or role      | Eligibility                                                                |
|--------------------|----------------------------------------------------------------------------|
| Article or service | At least one published translation                                         |
| Tour               | At least one published translation and at least one assigned country       |
| Country derivative | At least one assigned tour with an eligible published translation          |
| BODY               | Additionally referenced by an eligible published translation of that owner |

An English publication can make the shared cover public while its Armenian detail page still returns 404.
Draft-only and unreferenced BODY images stay private. Unknown IDs, invalid variants, stale hashes and
ineligible images return 404 with `no-store`. Never substitute another image on a failed media request.
The editor-only preview accepts drafts and unreferenced uploads with `private, no-store`.

### Validators and expiry

Send JPEG content type, content length, a strong quoted SHA-256 ETag, Last-Modified from the stored
variant, `X-Content-Type-Options: nosniff` and `Cache-Control: public, no-cache, must-revalidate, no-transform`.
Use [HTTP revalidation](https://www.rfc-editor.org/rfc/rfc9111.html) so the CDN can retain bytes while
checking eligibility with the origin on every reuse. Long immutable caching would delay withdrawal.

- Evaluate If-None-Match before If-Modified-Since. Return validators and caching headers on 304 without
  reading the byte column. HEAD has no body.
- Replacing bytes changes the digest. An obsolete URL or withdrawal of the last eligible translation
  returns 404 on the next request, including a conditional request. Disable stale-on-error delivery.
- Allow shared caching only for public media under this policy, local public assets and fonts, and existing
  public destination covers under their current one-hour policy. Use long caching only for versioned
  static assets. Public media delivery must remain independent of locale and session.
- Bypass shared caching for HTML, `/staff/**`, `/questionnaire`, `/questionnaire/**`, `/callback`, submissions,
  authenticated or session-specific responses, CSRF-bearing content, Set-Cookie responses, private
  redirects and errors. Keep questionnaire results `no-store`. Home includes a live questionnaire form.
- Keep provider configuration outside the repository and leave production properties untouched. Review
  CDN routing and residency against ADR 0001. No application `img-src` directive was found. Keep image URLs
  compatible with `img-src 'self'` and check deployment CSP before launch.

## Rendering

Resolve tour images in one place for all-tour and country lists, detail pages, homepage featured tours
and recommendations. Prefer the tour cover, then the lowest-ID assigned country with DETAIL, then
a branded tile. Filter countries for eligibility before ordering by ID.

On country upload or replacement, generate SMALL and CARD as before. Generate DETAIL from the
orientation-normalized upload before producing the 640 px destination image. Require at least
1280 × 720 px inside the centered 16:9 crop of the upright original for fallback eligibility. Use the
[shared upload limits](#automatic-resizing) and existing grid routes. Countries without DETAIL remain usable on
destination grids only until a qualifying original is uploaded. Show this status to editors.
Replace derivatives atomically so a smaller replacement clears any old DETAIL. Never upscale
the stored destination image or serve it in place of DETAIL.

Use common Thymeleaf fragments and batched metadata lookups. Preserve ordering, filtering and deduplication.
Use branded fallbacks for missing article and service covers too.

For tour, service and article covers, including country fallbacks, use the current DETAIL URL as the sole `src`.
Omit cover `srcset` and use the same URL for any preload. Keep the source unchanged across viewport
sizes, pixel densities, scrolling, HTMX updates and JavaScript availability. Continue generating
all three sizes from the selected crop. DETAIL can shrink to 896 × 504 px under the encoding rules.
Reserve its actual dimensions and keep the displayed frame at 16:9.

The hero, destination grids, branded tiles and inline images are outside the DETAIL rule.

| Surface                                                 | Loading and candidates                                 |
|---------------------------------------------------------|--------------------------------------------------------|
| Homepage hero                                           | Existing credited 960 × 540 WebP, eager, high priority |
| Homepage featured tours, services and blog              | DETAIL, lazy and low priority                          |
| Catalogue, blog and service indexes and recommendations | DETAIL, including questionnaire result cards           |
| Detail pages                                            | DETAIL, eager for the leading cover                    |
| Long text                                               | INLINE_SMALL and INLINE, lazy                          |
| Questionnaire itinerary and assisted review             | Text-only itinerary with swaps and extras              |

Reserve intrinsic width and height. Emit at most one `srcset` candidate per actual width, including
when multiple kinds share one payload. Match `sizes` to card columns and reading width.
Lazy-load below the fold. Crop cards with `object-fit: cover`. Use natural
height and responsive width for inline figures. Stack successive figures with consistent vertical spacing
and optional `figcaption` in the reading column. Keep images out of summary text.

**Equal dimensions.** For inline previews, prefer fewer bytes at the
same dimensions, then higher JPEG quality. For lightboxes, prefer higher quality, then fewer bytes.
Break remaining ties by the usual variant for the surface. Apply this to fallback `src`, responsive
candidates, direct links and preloads using metadata alone. All covers always use DETAIL.

Use empty alt text for decorative covers beside a matching title. Detail covers use localized alt text
when supplied, otherwise empty alt text and an editor warning. Omit missing captions. Never borrow
metadata from another language. Escape all alt text and captions.

### Detail-page lightbox (inline option B and cover option C approved)

On article, service and tour detail pages, place the owner's explicitly uploaded cover first, followed
by inline figures rendered in the active translation in reading order across fields. Keep country
fallback covers and branded placeholders static and outside the gallery. Open at the selected image.

Link to the largest available rendition for each image, normally DETAIL or INLINE, using the
higher-quality choice at equal dimensions. These links work without JavaScript.
Give the cover link a localized accessible name even when cover alt text is empty. Enhance these links
with an accessible modal dialog. Load the selected image on demand. Use the current image's localized
alt text and optional caption.

**Continuous navigation (approved, option B).** Support Enter to open. Left and Right arrows, horizontal
swipes and visible previous and next buttons follow the same order. Next on the last image opens the
first. Previous on the first opens the last. Show a visible position indicator such as `3 / 8` and
announce position changes to screen readers. Hide navigation controls and disable navigation gestures
and shortcuts for a single image. Keep the close button available.

Give the dialog and controls localized accessible names, move focus into the dialog and keep it there
while open. Close with Escape or a visible close button and restore focus to the originating link.
Preserve browser pinch zoom.

**Browser history (approved, option B).** On opening, capture the page scroll position and originating
link and add one history entry for the lightbox. Navigating between images adds no entries. Back closes
the lightbox and restores the original scroll position and focus. Escape and the close button return
to the same page entry without leaving an extra Back step or navigating away from the page.

**Forward navigation (approved, option B).** Update the existing lightbox history entry with the
selected image on every navigation. After Back closes the lightbox, Forward reopens the last viewed
image using that entry without adding another. If the image is unavailable, preserve its position and
apply the localized error and retry behavior below.

**Shareable links (approved, option B).** Use the page URL with a fragment such as `#image-184`,
where 184 is the image ID. Update the fragment in the same lightbox entry as the selection changes.
On a fresh visit, match the ID only against eligible gallery links rendered on the published page in
the active language. If absent, display the page normally without opening the dialog or requesting
the missing image. Leave unrelated fragments alone. If a matching image fails to load, show the
usual error and retry controls.

For a valid direct link, replace the arriving entry with the page URL without the image fragment,
then add the single lightbox entry. Back closes the dialog on that page. Reuse existing lightbox
history state on reload or Forward so neither adds another entry.

**Share button (approved, option B).** Provide a keyboard-accessible, localized Share button in the
lightbox. On activation, share the current page URL including the selected image fragment through
native device sharing when available. Otherwise copy that URL to the clipboard. Never share the raw
media URL. Announce localized success or failure for the action taken. Treat dismissal of the native
share dialog as cancellation, with no clipboard write or error. If copying fails, offer the selectable
link for manual copying. Preserve the selected image and history entry throughout.

**Unavailable images (approved, option B).** If an image fails to load, show and announce a localized
error in its place. Preserve its position and the gallery total. Offer a localized retry button that
requests the same URL again. Never skip or substitute an image automatically. Keep navigation available
for multiple images and always allow closing, even if every image fails. A late retry response must
never replace a different image selected in the meantime.

**Adjacent preloading (approved, option B).** Only after the open lightbox's current image loads
successfully, request the previous and next images at low priority using the same wraparound order. **Connection
policy (approved, option B).** Skip speculative requests if the browser reports
`slow-2g`, `2g`, `3g` or enabled data saving. Otherwise allow low-priority adjacent preloading,
including when connection information is unavailable. Never preload the current
image or request the same neighbor twice. A single image has no neighbors. Preload failures must not
interrupt the current view or change the gallery position.

### Homepage transfer budget

The hero is 123,882 bytes. Use the original 1254 × 1254 logo at 147,363 bytes and retain a 128 × 128
derivative capped at 10 KiB for contexts that need it. Count all twelve cards because browsers can
fetch lazy images before scrolling. Twelve DETAIL JPEGs at 180 KiB total 2,211,840 bytes, up to 15 times the former
SMALL allowance. The same URL can be revalidated on detail navigation, but small screens may download
more pixels than they display. Measure loading time and transfer separately. KB below means 1,000 bytes.

| Initial first-party transfer                 | Allocation |
|----------------------------------------------|-----------:|
| Existing hero                                |     124 KB |
| Original logo and flags                      |     148 KB |
| Six tours, three services and three articles |   2,212 KB |
| Fonts, compressed HTML, CSS and JavaScript   |     200 KB |
| Estimated total                              |   2,684 KB |

Measure rather than assume the budget passes. Require the mobile hero to stay within 200 KB and initial
first-party homepage transfer within 2,750 KB in HY, EN and RU.

## Inline editing and rendering

**Visual editing (approved, option B).** In Quill, display each valid standalone `[image:ID]` paragraph
as an image preview using the authorized editor preview route and the owner's gallery metadata. Include
an editable plain-text caption for the active language and a keyboard-accessible removal control.
Removing a preview removes only that placement. Keep the gallery image and its metadata intact.

On ordinary and HTMX submissions, serialize each preview back to its standalone marker paragraph.
Keep caption edits separate from rich text as localized image metadata. Never persist preview HTML,
controls or image URLs in the field. Rebuild previews on load and error redisplay. Leave invalid
markers visible for correction. Keep the sanitizer allowlist unchanged.

**Caption synchronization (approved, option A).** Keep one pending BODY caption per image ID and
active language. Editing or clearing it in Quill immediately updates the gallery and vice versa.
Submit a single value per image. Without JavaScript, use the gallery as the sole caption editor.
In both modes, only the translation save commits pending translation edits. Independent gallery metadata saves
update alt text without writing pending captions.

**Caption saving (approved, option B).** Stage caption edits by image ID and active language
until the editor explicitly saves the translation. Under the parent lock, validate the translation,
caption values and submitted revision together. Commit translation content and localized caption
changes in one transaction. On validation failure or conflict, persist neither and redisplay both
the submitted text and unsaved captions for correction.

**Placement removal (approved, option A).** Removing an image from the text leaves its pending
caption in the gallery, including an intentional clearing. Save that caption with the translation
even if the image is no longer placed. Reinsertion uses the pending value before save and the stored
localized caption after save.

Use the article body, service description, tour itinerary and signature experience. Exclude summaries,
audience, CTA, titles and fixed pages. Example canonical source:

```html
<p>We begin the morning at the monastery.</p>
<p>[image:184]</p>
<p>After lunch, the route continues through the valley.</p>
```

1. Sanitize with the existing allowlist on save and render. Continue removing authored images, picture,
   SVG, scripts, event attributes and embeds. Parse the sanitized DOM with jsoup.
2. **Malformed markers (approved, option A).** Recognize only an entire standalone paragraph containing
   a positive numeric image ID. Reject the entire save, including a draft save, for malformed markers
   such as `[image:abc]`, an unclosed `[image:42` or a marker embedded in a sentence. Identify the
   affected field in a localized error and show the correct standalone syntax. Preserve all submitted
   field values for correction, including the invalid marker. Redisplay rich text safely through the
   existing sanitizer and escape source textarea content. Persist no changes on failure.
   Also reject foreign IDs, missing images, covers and markers in disallowed fields on save.
   A marker alone cannot satisfy a required textual field.
3. **Placement (approved, option B).** Allow each BODY image ID at most once per owner translation
   across all eligible fields. On every save, including drafts, validate the resulting translation
   as a whole. Reject duplicates within a field or across fields with a localized error identifying
   the image and affected fields. A tour may move an image from itinerary to signature experience in
   one save. Other languages may place the same image independently.
4. Allow draft references to a shared upload without localized alt text, with a warning. Require alt text
   in the selected language for every used image on publication, republication and published save.
   Reject shared changes that invalidate any published translation. No per-language file upload is needed.
5. Keep image paragraphs separate from `[[key|label]]` activity resolution. Build figures from trusted
   metadata after final sanitization. Remove the redundant second sanitization in `BlogController` that
   would strip generated figures. Omit unresolved historical figures and record a diagnostic without PII.
6. Remove image paragraphs from recommendation itineraries, assisted review and readable snapshot text.
   Preserve activity substitutions, extras and ordinary copy. Keep immutable JSONB v5, replay comparison
   and historical reads independent of image IDs, tokens, captions, URLs or live bytes.

Use one marker parser for editing, publication, rendering, deletion and public eligibility. Require a
top-level paragraph containing only plain text matching `[image:ID]` after trimming surrounding
whitespace. ID uses ASCII digits, starts at 1–9 and fits a positive Java `long`. Detect the reserved
`[image:` prefix in decoded text across formatting boundaries, case-insensitively. Reject split,
formatted, nested or incorrectly cased markers. Check the exact parsed ID in eligible published fields
of the owner, so ID 18 never matches 184. Do not fetch variant bytes for reference checks.

## Staff workflow and lifecycle

Use the existing article, service and tour editors and shared translation view. Require current editor
access for every read and write, including previews. Agent-only staff receive 403. Require CSRF on writes,
validated form records, constructor injection and localized HY, EN and RU labels and errors.

- Allow optional cover upload during creation, including `/staff/editor/blog/new`. Save parent and image
  atomically. Offer preview, replace and remove on existing owners. Reject simultaneous replace and remove.
  Use multipart forms with `hx-boost="false"`, preserve text on errors and prompt for file reselection.
- After creation, provide a gallery with thumbnails, upload, replace, localized alt text and caption,
  move up/down and delete controls.
- Show each thumbnail beside the translation field. Insert a standalone preview at the Quill
  selection. Without JavaScript, edit captions in the gallery and show the
  exact token and an example for copying into the source textarea. Gallery order affects only the editor.
- Replacement keeps the image ID. Apply the replacement review below to both cover and BODY uploads.
  Block deletion while any draft, published or withdrawn translation
  references the image. Show the languages and fields to edit first.

### Inline batch uploads (approved, option B)

Accept one to five files on the BODY upload endpoint, with or without JavaScript. Reject selections
over five before processing. Keep covers and replacements single-file. Process files sequentially in
selection order, releasing decoded image buffers between files. Continue after individual validation
or encoding failures. Preview transparent PNGs before saving and preserve the order of accepted images.

**Remaining capacity (approved, option A).** Show the number of remaining BODY slots out of twelve
before upload, including without JavaScript. Refresh the count after uploads and deletions. Accept valid
images in selection order until capacity is reached. Invalid files consume no slots. Once full, skip
processing each remaining file and report it individually as exceeding capacity. Report each result by
selection position with a localized reason for each failure. Recheck the revision and available slots
under the parent lock before writing. A stale submission still returns 409 without saving the batch.

**Mid-batch overload (approved, option A).** On queue rejection or timeout, stop processing the batch.
Apply the same review, revision and capacity checks to successfully processed images and save them
without waiting for a retry. In the HTTP 503 response, show saved images, individual validation
failures and unprocessed files separately by selection position and filename. Mark the interrupted
file and all subsequent unattempted files for retry. Refresh the gallery, revision and remaining slots
after commit. Retry only the unprocessed files in their original order, without resending saved files.
An image awaiting mandatory preview confirmation is pending, never reported as saved or failed.
Keep its preview available separately from Retry. Confirm it against the updated revision and capacity.
If the original revision is stale, the 409 rule takes precedence over partial success.

**Manual retry (approved, option A).** With JavaScript, retain only unprocessed files in page memory
across gallery updates. Enable the localized Retry button after the server's `Retry-After` delay.
Submit only on explicit activation. Never persist file bytes in browser storage. Release file references
on success or cancellation. Without JavaScript or after a reload, show the remaining filenames in order
and request reselection. Keep filenames separate from file bytes so the list can survive a reload.

**Retry filenames (approved, option A).** Keep only the ordered remaining filenames in the authenticated
server session, scoped to the editor and owner type and ID. Expire the list 30 minutes after recording
it. Reloading the editor does not extend its lifetime. Clear the list after successful retry, explicit
cancellation or logout. Never store file bytes or client paths in the session. Escape filenames on display.

**Multiple tabs (approved, option A).** Keep one pending list per editor and owner in the session.
The latest failed batch replaces the previous list. Keep actual files isolated in each tab's memory.
Associate each list with a distinct retry identifier, even when filenames match. Atomically check
that identifier before updating or clearing the list on retry or cancellation. An older tab's retry
or cancellation must leave a newer list intact.

**Exact duplicates (approved, option B).** Compare the SHA-256 of the original upload bytes before
processing against BODY images of the same owner, including earlier accepted files in this batch.
While slots remain, reject each duplicate without consuming a slot. Show a localized error with the
matching image's thumbnail and copyable marker after saving the accepted files. Once full, the capacity
rule above takes precedence. On replacement, exclude the image being replaced from the comparison.
Recheck uniqueness under the parent lock. Covers and other owners are outside this check.

### Independent gallery actions (approved, option B)

Gallery actions preserve pending captions alongside translation input without committing them.
Restore pending values after gallery refreshes, including deliberately cleared captions.
Never require a translation save or validate unsaved copy as
a condition of using the gallery. Check publication rules against persisted translations.
With HTMX, update the gallery and relevant revision fields without replacing the translation editor.

Without JavaScript, use gallery submit buttons with their own form actions and `formnovalidate` so the
browser submits current translation fields alongside the gallery action. Validate the gallery action
on the server. Carry unsaved translation values through confirmations, cancellation, success and errors,
including 409 responses. Redisplay them safely using the existing rich-text and escaping rules.

After a successful action, account for the editor's own media changes in the revision used for the next
save. Never replace a stale translation revision with a newer one from another editor. Preserve the
unsaved input and report a conflict if the underlying translation changed.

**Unsaved references (approved, option A).** Block BODY deletion while the current editor form contains
a marker for that image, even if no saved translation references it. Identify the field in a localized
error and let the editor remove the marker manually. Preserve all input. Removing an unsaved-only
marker requires no translation save. A saved reference must still be removed and saved first.

For both HTMX and no-JS flows, POST current field values to request confirmation, synchronizing Quill
first when active. Carry the values through confirmation and recheck on the final POST alongside the
locked check of all saved translations. Never put unsaved text in a URL. Other tabs' unsubmitted edits
are unavailable to the server and remain subject to missing-image validation on save.

**Deletion with a pending caption (approved, option A).** For an otherwise deletable BODY image,
compare its pending caption with the stored value in the active language. If changed, including an
intentional clearing, warn in the existing localized confirmation that deletion will discard the edit.
Preserve the pending value on cancellation or failure. Only after deletion commits, discard the
deleted image's pending caption. Keep all other pending captions and translation input intact.

### Preview and confirmation

For mandatory previews, return the optimized preview and a signed confirmation token bound to the
editor, owner or creation form, revision, upload digest, crop and output hashes. Keep previews private
and uncached. Hold the selected file in page memory with JavaScript. Without JavaScript, show the
server-rendered preview and ask for the same file again to confirm. Verify the token and recompute
the hashes on submission. A changed file or crop requires a fresh preview. Never put uploads in the
session. Discard temporary files at request completion. Apply the encoding limit per processing pass.

### Interactive cover cropping (approved, option C)

On creation, upload and replacement, start with the largest centered 16:9 crop. Let editors pan and
zoom within a fixed frame, reset and preview the result before saving. Support mouse, touch and keyboard
controls with visible focus and localized labels. Without JavaScript, offer numeric crop position and
zoom inputs with a server-rendered preview. Preserve other form input across previews.

Report the upright original dimensions in `Cover-Width` and `Cover-Height` even when the guide is smaller.
Allow zoom down to 1280 × 720 original pixels, including on a 4624 × 3472 upload. Use these coordinates
for interactive controls, numeric inputs, preview and confirmation. Validate the submitted crop on the
server, rejecting undersized or out-of-bounds
selections even when client controls are bypassed. Generate SMALL, CARD and DETAIL from the same
16:9 rectangle. Changing the crop invalidates any previous replacement confirmation. Before saving,
tell editors to keep the rights-cleared original. To recrop a saved cover, upload the original again
through the replacement workflow, including published replacement review when applicable.

### Published replacement review (approved)

For a shared cover, include every published translation of the article, service or tour. For a BODY
image, include each published translation that references it, once per language. If none are affected,
allow replacement without this review.

Before changing live bytes, show the proposed image (including the final cover crop) alongside each
affected language's stored alt text and caption. Require the editor to review both and explicitly
acknowledge each language, then confirm replacement for all listed languages. Allow corrections to
alt text and corrections or removal of captions. Captions remain optional in every language.
Keep pending Quill and gallery caption edits separate from the stored values under review. Preserve
these edits through replacement, cancellation and failure until the translation is explicitly saved.
Keep the existing alt rules. A published BODY reference requires nonblank localized alt text. A cover
may retain empty alt text after review with the existing warning.

Bind confirmation to the reviewed image, alt text, captions and owner revision. Under the parent lock, recheck
the affected languages and references. Return 409 and require fresh review if the stored state changed.
Commit the replacement and reviewed metadata together. Cancellation, incomplete review or validation
failure leaves live bytes and metadata unchanged.

**Caption conflicts (approved, option A).** If replacement changes a stored caption and a pending
edit for the same image and language differs from the reviewed value, show both versions side by
side, labeling empty values explicitly. Require a choice per conflict: Keep my edit, Use reviewed
caption or Edit manually. Offer all three choices in the gallery with or without JavaScript. Keep
unresolved conflicts through gallery actions and validation errors. Block the entire translation save
on the server until all conflicts are resolved. Synchronize each chosen value with Quill when present
and commit pending changes only with the translation. Identical values require no choice.

**Stale caption resolutions (approved, option A).** Under the parent lock, compare the stored captions
with the versions used for resolution. If a reviewed caption changed again, reject the entire save
with a localized HTTP 409 response. Preserve all unsaved work, including manual edits and choices for
unchanged captions. Reopen only changed conflicts, showing the editor's pending value alongside the
latest stored value. Recheck on resubmission. Keep independent stale checks for other content intact.

Under each owner editor URL, use these relative endpoints:

```text
POST /media/cover
POST /media/cover/remove
POST /media/body
POST /media/{imageId}/replace
POST /media/{imageId}/translations/{language}
POST /media/{imageId}/move
POST /media/{imageId}/delete/confirm
POST /media/{imageId}/delete
```

Serialize changes on the existing parent lock. Include ordered image IDs, roles, variant hashes,
dimensions and localized metadata in the relevant canonical revisions and whole-object delete revision.
Recheck the submitted revision, ownership, count, references and publication invariants under the lock.
Preserve the winning edit and return localized 409 on stale media submissions. Return 404 if deletion won.

| Action                   | Outcome                                                                             |
|--------------------------|-------------------------------------------------------------------------------------|
| Article deletion         | Cascade translations, images, variants and localized metadata                       |
| Service or tour deletion | Existing inquiry FK blocks deletion, otherwise cascade media with the parent        |
| Country deletion         | Existing restrictions remain and derivatives cascade                                |
| Withdrawal               | Retain media for editing and republication, reevaluate public eligibility           |
| BODY deletion            | Confirm and remove only after saved references and current-form markers are cleared |

## Capacity and backup rehearsal

| Image                                         |   Maximum | Planning average |
|-----------------------------------------------|----------:|-----------------:|
| Cover                                         |   240 KiB |          150 KiB |
| Inline                                        |   260 KiB |          160 KiB |
| Country derivatives                           |   240 KiB |          150 KiB |
| Owner with one cover and twelve inline images | 3,360 KiB |      About 2 MiB |

| Example content | Owners |      Inline images per owner | Estimated stored images |
|-----------------|-------:|-----------------------------:|------------------------:|
| Tours           |    100 |                            5 |                  93 MiB |
| Services        |     20 |                            2 |                   9 MiB |
| Articles        |    300 |                            4 |                 231 MiB |
| Total           |    420 | 1,740 inline images in total |           About 333 MiB |

At variant caps this example needs about 540 MiB before destinations, other database data, storage overhead,
row versions, WAL and retained backups. Expect limited further compression of JPEGs in a dump.

Add a [backlog](BACKLOG.md) restore rehearsal in Armenia. Compare owner, image, variant, payload and translation
counts, byte lengths and SHA-256 digests. Decode restored images and check for orphans and invalid references.
Exercise public covers and figures, draft and withdrawal restrictions and independent inquiry snapshots.
Measure dump size, backup duration and restore duration.

## Documentation changes and delivery order

In M0, update [CONTRACT.md](CONTRACT.md) with the following rules.

- **Database baseline.** Record the approved M1 exception. Recreate disposable development databases
  that used the previous V1. Never apply the revised baseline as an upgrade or repair an existing checksum.
- **Publication and editing.** Adopt the owner limits, shared covers, published-reference requirement,
  localized alt text, parent locks and revision rules above.
- **Rich text.** Preserve the HTML allowlist and adopt the standalone marker grammar, allowed fields,
  ownership validation, required-text rule and trusted figure rendering.
- **Deletion.** Update the article, service, tour and country rows with the cascades above and add
  referenced BODY image restrictions.
- **Caching and snapshots.** Require publication checks before conditional responses, exclude private
  flows from shared caching and strip image paragraphs before freezing v5 inquiry text.

In [PLAN.md](PLAN.md), place M1–M7 after frontend slices 1–5 and before public and staff acceptance.
Keep completed F6/F7 work if already underway. Integrate the components into F6 and F7 before F8.
The delivery status does not identify the last completed frontend slice. Update the frontend guide's
country-only fallback and backup checklist in M0.

### Expected file inventory and acceptance per slice

List exact paths again before editing each slice. A plus marks a new file and a tilde marks an edit.
Brace groups enumerate individual files under these prefixes.

```text
J = src/main/java/am/mghon/_43/
T = src/test/java/am/mghon/_43/
R = src/main/resources/
V = src/main/resources/templates/
A = src/main/resources/static/assets/
F = src/main/frontend/
```

### M0 — Record approved rules

```text
~ docs/CONTRACT.md
~ docs/PLAN.md
~ docs/frontend/README.md
~ docs/BACKLOG.md
```

Verify ADR alignment, publication rules, baseline policy, backup steps and frontend budgets.

### M1 — Storage and bounded processing

```text
~ R/db/migration/V1__baseline.sql
~ R/application.properties
~ J/catalog/DestinationCoverUpload.java
+ J/media/{MediaImage,MediaVariant,MediaVariantPayload,MediaTranslation}.java
+ J/media/{MediaRole,MediaVariantKind,MediaOwner}.java
+ J/media/{MediaImageRepository,MediaVariantRepository,MediaTranslationRepository}.java
+ J/media/{MediaStorage,PostgresMediaStorage,MediaVariantData}.java
+ J/media/{ImageDecoder,ImageVariantGenerator,InvalidImage}.java
+ J/media/{MediaProcessingLimits,MediaProcessingQueue}.java
+ T/media/{MediaPersistenceTests,ImageVariantGeneratorTests}.java
~ T/catalog/DestinationCoverUploadTests.java
~ T/questionnaire/BaselineStartupTests.java
```

Verify a fresh PostgreSQL installation with Flyway validation enabled, V1 as the sole migration and all
six structural seed rows preserved. Verify constraints, byte round trips and bounded generation.
Exercise the [shared resizing rules](#automatic-resizing) through editor upload, preview where available,
save and replacement. Use 4624 × 3472 JPEG and PNG fixtures across all owners, including a 2.46 MB photo.
Check an off-center 1280 × 720 selection against the preview and saved image with and without JavaScript.
Verify region and country tiles fit both output caps and a qualifying country supplies a separate DETAIL.
Focus decoder tests on exact and over-limit bytes, sides and pixel counts, odd dimensions, rotated and
mirrored crops, malformed files, transparency and sources on both sides of 12 million pixels.
Verify that only delivery variants and metadata persist after processing editorial uploads.
Verify identical INLINE_SMALL and INLINE outputs share one payload with two working lookups. Test
different bytes at equal dimensions, replacement cleanup and cascading deletion.
Test exact minimums, insufficient cover width or height, 639 px inline width and rotated inputs.
Verify transparent pixels become white and partially transparent edges blend correctly before encoding.
Verify the default and configured concurrency limits across simultaneous uploads, bounded queue
admission and slot release after processing failures. With two active images and five waiting, verify
immediate rejection of the eighth. Test the 15-second wait limit, independent configuration overrides
and that expired work never runs.
Verify qualities 85, 80, 75 and 70 at the initial size, followed by 90%, 80% and 70% of that size at
quality 70. Test early success, success on attempt seven and localized rejection without partial writes
or an eighth attempt if the cap still fails.
Verify fractional results below, at and above half a pixel, including 645 px at 90% rounding to
581 px, and the one-pixel minimum on both axes.

### M2 — Delivery, eligibility and validators

```text
+ J/media/{MediaService,MediaController,MediaUrls,MediaReference,MediaAccess}.java
~ J/media/{MediaImageRepository,MediaVariantRepository}.java
~ J/staff/StaffSecurity.java
+ T/media/{MediaControllerTests,MediaAccessTests}.java
~ T/staff/StaffIntegrationTests.java
```

Verify eligibility, staff preview, conditional requests and missing countries. Deny public BODY delivery
until M5 implements reference eligibility.

### M3 — Cover editing and deletion

```text
+ J/media/{MediaEditorController,MediaEditorService,MediaEditorForms,MediaRevision}.java
+ J/media/MediaPreviewConfirmation.java
~ J/media/MediaService.java
~ J/blog/{BlogEditorController,BlogEditorForms,BlogEditorService}.java
~ J/showcase/{ServiceEditorController,ServiceEditorForms,ServiceEditorService}.java
~ J/catalog/{CatalogEditorController,CatalogEditorForms,TourEditorService}.java
~ J/catalog/{DestinationEditorService,CatalogEditorQueries,CatalogEditException}.java
+ V/editor/media.html
+ A/cover-crop.js
~ F/tailwind.input.css
~ A/tailwind.css
~ V/editor/{blog-article,service,tour,delete-confirmation}.html
~ R/{messages,messages_en,messages_ru}.properties
+ T/media/{MediaEditorTests,MediaConcurrencyTests}.java
~ T/blog/BlogEditorTests.java
~ T/showcase/ServiceEditorTests.java
~ T/catalog/{CatalogEditorTests,CatalogEditorControllerTests,DestinationEditorTests}.java
~ T/foundation/MessageBundleTests.java
```

Keep owner locking in the feature services and preserve package-private repository boundaries. Verify creation,
replacement, removal, country derivatives, CSRF, roles, stale writes, file reselection and inquiry restrictions.
Verify cover replacement requires alt text and caption review in every published language and explicit
confirmation. Test retaining, correcting and clearing optional captions.
Verify pan, zoom, reset, keyboard and no-JS previews, rotated sources, invalid crop rejection, matching
framing across variants, the zoom limit, server rejection of undersized crops and renewed confirmation
after a crop change.
Verify transparent cover previews before creation and replacement, including no-JS and cancellation.
Reject preview confirmations with a changed file, crop, editor, owner or revision. Verify temporary
files are released after preview, cancellation and failure.

### M4 — Public covers and homepage budget

```text
+ J/media/CoverResolver.java
~ J/media/{MediaReference,MediaService}.java
~ J/catalog/{CatalogService,TourTranslationRepository}.java
~ J/blog/{BlogService,BlogTranslationRepository}.java
~ J/showcase/{ServiceShowcaseService,ServiceTranslationRepository}.java
~ J/questionnaire/QuestionnaireController.java
+ V/media.html
~ V/{layout,catalog,tour-detail,blog,blog-detail,services,service-detail}.html
~ V/home/sections.html
~ V/questionnaire/results.html
~ F/tailwind.input.css
~ A/tailwind.css
+ A/logo-small.jpg
~ R/{messages,messages_en,messages_ru}.properties
+ T/media/CoverResolverTests.java
~ T/catalog/{CatalogControllerTests,DestinationCatalogControllerTests}.java
~ T/blog/BlogControllerTests.java
~ T/showcase/ServiceShowcaseTests.java
~ T/questionnaire/QuestionnaireControllerTests.java
~ T/pages/SitePageControllerTests.java
```

Verify every surface, deterministic country fallback, layout reservation, batched metadata and measured transfers.
Assert DETAIL-only markup and requests for covers including country fallbacks, including downscaled outputs and no-JS
views. Test missing DETAIL, lowest eligible country ID and replacement with a smaller upload.

### M5 — Token rules and snapshot isolation

```text
+ J/media/{ImageMarkers,InlineImageService}.java
~ J/media/{MediaAccess,MediaService,MediaImageRepository}.java
~ J/blog/BlogEditorService.java
~ J/showcase/ServiceEditorService.java
~ J/catalog/{TourEditorService,TourItinerary}.java
~ J/recommendation/RecommendationService.java
~ J/questionnaire/QuestionnaireItinerary.java
~ J/inquiry/{AssistedInquiry,InquiryController}.java
~ R/{messages,messages_en,messages_ru}.properties
+ T/media/{ImageMarkersTests,InlineImageServiceTests}.java
~ T/foundation/RichTextTests.java
~ T/catalog/TourItineraryTests.java
~ T/recommendation/RecommendationServiceIntegrationTests.java
~ T/inquiry/InquiryIntegrationTests.java
```

Keep `foundation/RichText.java` unchanged. Verify sanitizer behavior, marker grammar, ownership,
publication, substitutions, BODY eligibility and snapshot independence.
Test duplicate IDs within a field and across tour fields on draft and published saves, moving an image
between fields in one save and independent reuse across languages.
Verify malformed markers block draft and published saves without persisting partial changes.

### M6 — Gallery and placement

```text
~ J/media/{MediaEditorController,MediaEditorService,MediaEditorForms}.java
~ J/media/{MediaRevision,InlineImageService,MediaTranslationRepository}.java
+ J/media/{MediaBatchUpload,MediaRetryList}.java
+ A/media-gallery.js
~ J/blog/{BlogEditorController,BlogEditorService}.java
~ J/showcase/{ServiceEditorController,ServiceEditorService}.java
~ J/catalog/{CatalogEditorController,CatalogEditorQueries,TourEditorService}.java
~ V/editor/{media,translation,blog-article,service,tour}.html
~ A/rich-text.js
~ F/tailwind.input.css
~ A/tailwind.css
~ R/{messages,messages_en,messages_ru}.properties
+ T/media/InlineMediaEditorTests.java
~ T/media/MediaConcurrencyTests.java
~ T/blog/BlogEditorTests.java
~ T/showcase/ServiceEditorTests.java
~ T/catalog/CatalogEditorControllerTests.java
~ T/foundation/MessageBundleTests.java
```

Verify local Quill and source round trips, keyboard and no-JS placement, HTMX synchronization, translated
metadata, reordering, limits and referenced deletion.
Verify preview insertion and restoration, localized caption editing, placement-only removal and exact
marker serialization without preview markup on ordinary and HTMX submissions.
Verify atomic saves, rollback for invalid text or captions, stale revisions and preservation of unsaved
captions through gallery actions, validation errors and cancellations.
Test immediate two-way caption editing and clearing, language isolation, one submitted value per image
and gallery-only caption editing without JavaScript. Verify an alt text save leaves captions pending.
Remove a placement after editing or clearing its caption. Verify reinsertion before save restores the
pending value and saving without reinsertion persists that value for later reuse, including without JS.
Verify localized field errors and preservation of submitted content after malformed markers in Quill,
HTMX submissions and the no-JavaScript source editor.
Exercise gallery actions with incomplete unsaved copy in HTMX and no-JS flows. Verify confirmation,
cancellation and errors preserve input, only media persists, a subsequent explicit save succeeds after
the editor's own gallery change and a concurrent translation edit still raises a conflict.
Test unsaved-only deletion blocks in HTMX and no-JS flows, retry after manual marker removal without
saving, saved references still blocking deletion and a new reference appearing before final confirmation.
In both flows, verify the warning for edited or cleared captions, preservation on cancellation or stale
confirmation, and removal of only the deleted image's pending caption after a successful commit.
Verify transparent inline upload and replacement previews before saving, with and without JavaScript.
Test one, five and six files, sequential processing, a failed middle file, all-invalid batches,
ordered partial success, per-file errors and concurrent uploads near the owner limit.
Submit four valid 2 MiB images and one 8 MiB file through multipart parsing. Verify four saves and
one size error. Verify a request over the overall limit returns localized HTTP 413 with no writes.
Test the full multipart body at 30 MiB and one byte over. Verify a configured override changes only
the request threshold, leaving the per-image and file-count limits intact.
Verify HTTP 503, `Retry-After`, localized feedback and preserved editor input for queue saturation and
timeout, including during a batch, with HTMX and without JavaScript.
Interrupt a five-file batch at file four. Verify files one through three persist once, the response
identifies four and five as unprocessed, and retry processes only those two. Verify earlier invalid
files retain their validation errors and stay out of the retry set.
Verify both overload responses use the default 15-second delay and honor an independent override
without increasing the delay on repeated failures. Verify Retry stays disabled until the delay expires,
no automatic upload occurs and only remaining files are sent on activation. Verify ordered filename
guidance and reselection after reload and without JS. Test overload with a transparent PNG awaiting
confirmation. Verify no premature save, duplicate retry or bypass of the owner limit.
Verify session isolation across editors and owners, expiry at 30 minutes despite reloads, and cleanup
on successful retry, cancellation and logout. Check that no upload bytes or client paths enter the session.
Test overlapping failures in two tabs with identical filenames. Verify the newest list survives late
success, failure or cancellation of the older retry and neither tab can access the other's file bytes.
With two slots left and five files, make the second invalid. Verify files one and three are accepted,
file two gets its validation error, files four and five each get a capacity error and the displayed
count drops from two to zero. Verify deletion restores a slot with and without JavaScript.
Verify renamed identical files, same-batch duplicates, replacement matching another BODY image,
thumbnail and marker feedback, and permitted reuse across owners and between cover and BODY roles.
Verify BODY replacement reviews only published languages referencing the image. Test partial review,
cancellation, changed references during review and atomic replacement with corrected alt text.
Verify optional caption review in each affected language and preservation of pending caption edits
without committing them on replacement, cancellation or failure.
Test all three resolutions with and without JavaScript, cleared and identical values, multiple conflicts,
and rejection of an unresolved submission without partial writes.
Resolve two conflicts, then change one stored caption concurrently. Verify HTTP 409, no partial writes,
all input preserved and only the changed conflict reopened with the latest value. Resolve it and retry.

### M7 — Figures and integrated verification

```text
+ J/media/InlineImageRenderer.java
+ A/inline-lightbox.js
~ J/media/InlineImageService.java
~ J/blog/{BlogController,BlogService}.java
~ J/showcase/ServiceShowcaseService.java
~ J/catalog/CatalogService.java
~ V/{media,blog-detail,service-detail,tour-detail}.html
~ F/tailwind.input.css
~ A/tailwind.css
~ R/{messages,messages_en,messages_ru}.properties
+ T/media/{InlineImageRendererTests,MediaLifecycleTests}.java
~ T/blog/BlogControllerTests.java
~ T/showcase/ServiceShowcaseTests.java
~ T/catalog/CatalogControllerTests.java
~ T/questionnaire/QuestionnaireControllerTests.java
~ T/inquiry/{FreshDatabaseSmokeTests,InquiryIntegrationTests}.java
~ docs/frontend/README.md
~ docs/BACKLOG.md
~ docs/PLAN.md
```

Verify editor-to-publication journeys, figures, withdrawal, deletion and snapshot stability. Carry the
performance, accessibility and restoration evidence into frontend acceptance.
Test equal-size encodings with different qualities and lengths. Verify one width in the inline preview,
the smaller preview file and the higher-quality lightbox link and preload.
Test direct links without JavaScript, cover-only and inline-only pages, cover-first
ordering, opening at the selected image, static country and branded fallbacks, localized captions,
keyboard and swipe navigation, screen reader announcements, focus containment and focus restoration.
Verify wraparound in both directions with arrows, buttons and swipes, matching visible and announced
positions after each change, and no navigation for a single image.
After multiple image changes and wraparound, verify one Back closes the lightbox and restores scroll
and focus. Verify Escape and the close button leave no extra Back step, including after repeated opens.
Verify repeated Back and Forward cycles restore the last viewed image without growing history. Test
Forward after withdrawal or replacement, including the localized error, retry and close controls.
Test shared cover and inline links, fragment updates, direct entry followed by Back, reload and Forward,
unrelated anchors and IDs absent from the active translation. Verify absent IDs trigger no media lookup.
Verify native sharing, cancellation, clipboard fallback, manual copying on failure and localized
feedback. After navigating between images, verify Share uses the current fragment without adding history.
Test network errors and stale URLs, successful retry in place, navigation during retry, and closing
after single-image or gallery-wide failure.
Verify preload timing and priority, wraparound, one- and two-image galleries and silent handling of
failed preloads. Verify suppression for each of `slow-2g`, `2g`, `3g` and enabled data saving, including
data saving with unknown connection quality. Allow preloading on `4g` or without connection information
unless data saving is detected.

## Verification checklist

Use JUnit Jupiter and PostgreSQL Testcontainers for persistence and migration checks. Write a failing
regression test first for any bug found. Establish the current status of the nine frontend failures
recorded in the contract before attributing failures to these slices.

| Area          | Cases                                                                                                                                  |
|---------------|----------------------------------------------------------------------------------------------------------------------------------------|
| Persistence   | Invalid owners, duplicate covers and variants, cascades, FK restrictions, hash integrity                                               |
| Processing    | Forged MIME, SVG, WebP, empty or truncated uploads, PNG CRC, pixel bombs, rotation, transparency, portrait, small inputs and byte caps |
| Publication   | Draft siblings, one published language, final withdrawal, unassigned tour, draft-only reference, stale hashes                          |
| Authorization | Anonymous, agent-only, editor, dual-role and disabled accounts, missing CSRF                                                           |
| HTTP          | GET/HEAD parity, validator precedence, 304 without byte fetch, withdrawal before 304, no session creation                              |
| Concurrency   | Simultaneous uploads at the limit, replacement, stale metadata, stale delete confirmation and deletion winning a race                  |
| Sanitizer     | External and same-origin injected img, data and javascript schemes, protocol-relative src, onerror, SVG and malicious captions         |
| Markers       | Invalid IDs, cross-owner and cover references, malformed or split markers, text-only requirements and placement per language           |
| Tours         | Fallback precedence, deduplication, swaps, extras and activity markers around images                                                   |
| Snapshots     | No image-specific content in frozen text, unchanged reads and replay after replacement or deletion                                     |
| Performance   | Bounded metadata queries, no variant bytes in card models and cold-cache homepage limits                                               |

- Run IDE analysis and JDK 25 `bash ./gradlew testClasses test check` after Java changes.
  Regenerate Tailwind through the pinned build when inputs change and compare two builds.
- Exercise HY, EN and RU on phone, tablet and desktop with standard forms, HTMX and JavaScript disabled.
  Check focus, keyboard controls, 44 px targets, screen readers, captions and layout stability.
- Fill all twelve homepage slots with worst-case covers. Record five cold-cache runs each on Home, detail
  and results under the same mobile 4G and CPU profile. Check the 200 KB hero and 2,750 KB initial Home limits.
  Test standard and high-density displays in HY, EN and RU with and without JavaScript. Count early lazy
  loads and record post-scroll transfer separately. Verify only DETAIL is requested for covers including country
  fallbacks.
- Test CDN revalidation and withdrawal in a disposable deployment. Complete a PostgreSQL backup and
  restoration rehearsal before launch.

## Launch verification

Review Quill previews and no-JS marker editing with editors. Check DETAIL crops with real photographs.
Verify that editors can locate and reupload their originals. Measure decoder memory under
concurrent uploads and the origin cost of mandatory revalidation. Verify provider residency and deployment
CSP. If the CDN cannot enforce revalidation and disable stale delivery, bypass it for media and serve
from the origin under the same policy. Record the evidence in M7 before launch.
