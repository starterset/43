# M7 integrated media verification · evidence updated 30 December 2026

**Hold F8 sign-off.** [Issue #19](https://github.com/starterset/43/issues/19) remains open.
The 23 December run found that service and tour editors lacked a first-upload control and that its simulated
maximum-size Home page exceeded the [parent issue](https://github.com/starterset/43/issues/1) budget without
JavaScript. The public smoke matrix below does not recheck those editor and transfer findings. Deployment,
screen-reader, real-photo and Armenia recovery checks below still need evidence.

## 30 December 2026 checkout check

At `b3c8d73f6054dbf0bdeb250a354990e020ee9d7f`, Temurin JDK 25.0.4 and the pinned Gradle 9.9.2
wrapper, `JAVA_HOME=/home/vahe/.sdkman/candidates/java/current bash ./gradlew testClasses test check`
passed. The suite reported 997 tests passed, zero failures and zero skipped; `check` also passed. None
of the nine historical frontend failures recurred. Node.js was 26.15.1.

The local Playwright smoke runner passed 72 checks against the server already responding at
`http://127.0.0.1:8080`: four public routes (`/`, `/tours`, `/services`, `/blog`), three locales, JavaScript
on and off, and three viewports. It found no HTTP errors, horizontal overflow, page errors or console errors.
A fresh app launch on port 8081 with the supplied disposable datasource settings failed PostgreSQL password
authentication for user `vahe`, so the existing server's database cannot be confirmed as that disposable fixture.
The IDE Browser could not connect after the smoke run. This matrix did not exercise staff editors, uploads,
screen-reader output, or transfer measurements; it does not close the outstanding acceptance items below. Keep
F8 sign-off on hold.

## Reproduce the local run

Use revision `47489eb926775bbbc2ce0c69b3c68fb48a8e616e` with the working tree's regenerated stylesheet.
The committed stylesheet at that revision differs. On Linux with Node 26.15.1 and Tailwind 4.3.5,
run the [pinned build](../FOUNDATION.md#local-frontend-assets) twice to temporary outputs. Both compared
equal with `cmp` against each other and the working asset, 45,772 bytes with SHA-256
`6d3e6932144d0f7214a43b55d876af89467dbea250c979b11098147e2e376ffb`.
Package this asset before repeating browser measurements.

Use Temurin 25.0.4 and the Gradle 9.9.2 wrapper from a disposable project copy. The focused
`bash ./gradlew bootJar test --tests 'am.mghon._43.media.*'` passed. Run
`bash ./gradlew testClasses test check` in a separate shell from the server. The initial full run
inherited the local profile and failed to initialize the mail health contributor in
`InquiryIntegrationTests`. That run was stopped and excluded from the baseline comparison.
The clean rerun passed all 925 tests across 48 classes with zero skips. None of the
[nine historical frontend failures](../CONTRACT.md#recorded-frontend-test-failures) recurred.

Start the JAR with the local profile on loopback, a fresh PostgreSQL 16.16 database and a temporary
editor. Follow the [HTTP seeder](../../tools/dev-seed/README.md) through plan and apply. The IDs below
refer to that fixture order. Use Chrome for Testing 160.0.8195.19 and Playwright 1.66.0-alpha-2026-12-10.

## Editorial and visitor checks

- Open `/staff/editor/{type}/1/translations/{language}?lang={locale}` for `blog`, `services` and `tours`,
  using HY, EN and RU with lowercase locale codes. Quill initialized in all nine views. For services
  and tours, all six lacked `#inlineImages`. The English forms offered replacement with 12 slots free.
  The English tour also lacked upload with scripting off. Retest first upload, placement and publication
  on both owner types before release.
- On article 1, disable scripts, preview the 1,024 × 576 DETAIL JPEG as a BODY upload, reselect it and
  confirm. Append `<p>[image:24]</p>` to the source in each published translation, using the returned ID.
  Save language-specific alt text and captions. All three public pages exposed cover then BODY.
  On the restored database, article 2 EN preview and confirm both returned 200 with `HX-Request: true`.
  In fresh sessions for each language, the first questionnaire answer advanced to step two via HTMX.
- Visit `/blog/1`, `/services/1` and `/tours/1` with each language, using HY at 390 × 844, EN at
  768 × 844 and RU at 1440 × 844. All nine returned 200. With scripting off, following the final
  gallery link opened a 1,024 px wide JPEG in every case. With scripts on, focus the first image and
  press Enter. Right Arrow twice showed the localized second position and wrapped on articles.
  Single-cover services and tours showed only Share and Close. Visible dialog buttons measured at least
  44 px on both axes. Escape restored focus in all nine cases.
- On restored article 1 EN, Left Arrow wrapped to `#image-24`. Back closed the viewer and restored
  focus. Forward restored image two. The accessibility tree exposed a named dialog, four named buttons,
  caption, localized alt and position. Actual spoken announcements still need a screen reader.

## Browser transfers

[All 114 observations](media-transfers.csv) include 45 primary runs, nine density and scripting checks
and 60 cap simulations. The timing columns show median navigation load event times in milliseconds
over five primary runs. Home transfers are in bytes. The final column shows the median initial
transfer across five simulated runs at DPR 2 without JS.

| Language | Home ms | Tour ms | Results ms | Home initial | Home after scroll | Initial covers | No JS initial at DPR 2 | No JS simulated cap |
|----------|--------:|--------:|-----------:|-------------:|------------------:|---------------:|-----------------------:|--------------------:|
| HY       |   2,028 |   1,777 |      2,774 |      697,901 |         1,899,271 |              1 |              2,541,505 |           2,677,223 |
| EN       |   2,974 |   1,797 |      1,884 |      829,750 |         1,726,610 |              2 |              2,500,693 |           2,637,275 |
| RU       |   2,734 |   2,115 |      2,449 |      699,898 |         1,899,271 |              1 |              2,543,502 |           2,679,200 |

1. Use fresh mobile contexts at 390 × 844, DPR 2 with touch and JavaScript enabled. Disable HTTP
   caching via CDP. Set 4× CPU slowdown, cellular 4G, 80 ms latency and 500,000 down / 125,000 up
   bytes per second. Run one lane per language. The local host also ran Gradle, so timings include
   contention. Repeat Home at DPR 1 and without JS at both densities.
2. Navigate to `/?lang=…`, `/tours/1?lang=…` and `/questionnaire/results`. For results, first complete
   the typical profile in a separate plain-form session with Hiking, Moderate, Comfort, Family,
   Armenia and skipped dates. Copy only cookies to each cold context. Check three recommendations.
3. Sum same-origin CDP `Network.loadingFinished.encodedDataLength` through network idle (500 ms).
   Record `loadEventEnd` separately. Scroll in 700 px steps, wait for media decode and another 500 ms.
   For supplemental runs scroll each cover into view. Allow 4.5 seconds with scripts on. With scripts
   disabled, all twelve covers finished before scrolling. Check again after at least 250 ms.
   Count later completions separately. Include non-image traffic such as staff login requests.
   Discard incomplete trials and retry timeouts. Verify every rendered media URL against the transfer
   list. All twelve distinct Home URLs (six tours, three services, three articles), one detail cover
   and three results covers used DETAIL. The hero transferred at most 124,274 bytes against 200,000.
4. For the supplemental `cap` rows, proxy Home on loopback. Insert a 12,072-byte JPEG comment after
   the start marker of each 172,248-byte cover, adjust content length, URL digest and ETag, and
   verify all twelve decode. These simulated 180 KiB payloads test transfer only. Run five cold
   contexts per language, DPR (1 and 2) and scripting mode. Two HY no-JS trials included a
   143-byte favicon 404. Every media request succeeded.

With JS disabled Chrome loaded all twelve covers before scrolling. The cap simulations passed the
[current 2,750 KB limit](../media-images-plan.md#homepage-transfer-budget) but exceeded 2,600 KB in
all three languages without JS. Resolve the threshold before sign-off. Repeat on the deployment with
actual launch photos and the production compression and cache settings.

## Upload load and image quality

Upload the same synthetic 4,624 × 3,472 JPEG (4,438,743 bytes) through the no-JS cover forms for
tours 1–14, services 1–4 and articles 1–5 in groups of three tabs. Select x=400, y=800 and width=1280.
Reselect the file for confirmation and acknowledge each published language. The resulting public crop
was 1,024 × 576 and 172,248 bytes. In the preview and confirmation pass, the application JVM started
at 1,082,884 KiB RSS and peaked at 1,149,652 KiB sampled from Linux process status every 100 ms.
This measures whole-process memory under mixed traffic. The save check saw removal controls for
21 of 23 owners. Tours 3 and 5 required serial retries. Both then showed the control. Investigate
the concurrent outcome before sizing the decoder pool.

To recreate the synthetic input, write these pixels into a browser canvas and export JPEG at quality 0.57.
The source SHA-256 was `9dd6df30a838072067c06455fe1cf71986b74dad48d56e151d104c5ea5b8a0ae`.

```js
const pixels = context.createImageData(4624, 3472)
let seed = 19
for (let i = 0; i < pixels.data.length; i += 4) {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0
    const x = (i / 4) % 4624
    const y = i / 4 / 4624
    const noise = seed / 4294967296 * 105
    pixels.data.set([x / 32 + noise, y / 24 + noise, 90 + noise, 255], i)
}
context.putImageData(pixels, 0, 0)
```

## Local recovery and withdrawal

After article placement, use `pg_dump -Fc`, create an empty second database and run
`pg_restore --exit-on-error`. The dump was 6,000,166 bytes. Restore took 42.496 seconds.
Compare data-only dumps for tables matching `*media*`, `*translation*` and `*inquiry*`. Prefix each
COPY data row with its schema-qualified table name and one space, sort in C locale and hash with SHA-256.
Both sets produced `8bb979b0cd8b707bb5e61c3071b6b41130a2e92f47480a9bc104431e4a1cd967`.

| Rows                                              |           Source |         Restored |
|---------------------------------------------------|-----------------:|-----------------:|
| Articles / services / tours / countries           |   7 / 5 / 14 / 6 |   7 / 5 / 14 / 6 |
| Images / variants / payloads                      |     24 / 71 / 71 |     24 / 71 / 71 |
| Media translations                                |                3 |                3 |
| Article / service / tour / site page translations | 21 / 15 / 42 / 6 | 21 / 15 / 42 / 6 |
| Historical inquiries                              |                0 |                0 |

On a second fresh cluster, backing up the restored fixture took 0.949 seconds (6,000,476 bytes).
Restoring that backup took 27.983 seconds. The sorted COPY rows across all tables matched byte for byte.
Each image had exactly one existing owner. The 14 tour, five article and four service covers and one
article BODY image all had variants. Every variant pointed to a payload for the same image, with no
unreferenced payloads. Each of the three saved markers referenced article 1's BODY image with matching
nonblank alt text in the active language.

All 71 restored payloads matched their stored length and digest and decoded to their stored dimensions.
Start a second application against the restore. Compare Home and article 1 in all languages plus
tour 1 and service 1 in the default language. The 17 distinct public media URLs matched across instances,
returned the expected URL digest and decoded on both.

On the restore, capture article 1 DETAIL, INLINE and INLINE_SMALL ETags. Withdraw EN, RU and HY
in order. After each change, send GET and HEAD with the original `If-None-Match`. Both methods returned
304 for all three resources after each of the first two withdrawals, then 404 with `no-store` after HY.
Republishing EN restored 304. Eligible responses used `public, no-cache, must-revalidate, no-transform`.
The local detail pages lacked a Content-Security-Policy response header.

## Outstanding release evidence

- Repeat with editors, real 2.46 MB photographs and PNGs across all owners including destination tiles.
  Compare preview and delivered crops, full zoom, replacement conflicts, failed uploads and original recovery.
- Complete the device and language matrix, including actual screen reader output, touch, share fallback,
  error recovery, slow-link preloads and keyboard focus containment.
- Test country fallback delivery. Verify deployment CSP, CDN revalidation, withdrawal and origin traffic.
  Check stale delivery during origin failure. Bypass an unsuitable CDN and retest directly at a healthy origin.
  Confirm provider, replica and backup residency. No disposable CDN or Armenia deployment was available.
- Rehearse recovery in Armenia with historical inquiries. Verify all references and publication states,
  read immutable snapshots as an agent and repeat the count, digest and decode checks.
