# Delivery status

| Slice                                                              | State                                                                                 |
|--------------------------------------------------------------------|---------------------------------------------------------------------------------------|
| 1. Foundation                                                      | Merged                                                                                |
| 2. Callback submission, notification, agent handling and retention | Merged                                                                                |
| 3. Tour catalog                                                    | Merged. Dedicated exact-date-gap and server-time-zone regression coverage unverified. |
| 4. Admin for tours and tags                                        | Merged                                                                                |
| 5. Questionnaire and recommendations                               | Merged                                                                                |
| 6. Result page to inquiry                                          | Merged                                                                                |
| 7. Services                                                        | Merged                                                                                |
| 8. Blog                                                            | Merged                                                                                |
| 9. About and Contacts                                              | Merged                                                                                |
| Admin and callback increments 1–10                                 | Merged                                                                                |
| [Frontend redesign](frontend/README.md)                            | Active                                                                                |

## Active work

The [frontend redesign](frontend/README.md#delivery-slices) remains active. F1–F5 passed the M1 prerequisites.
The Ember Banner, workspace navigation and rich-text changes ([#20](https://github.com/starterset/43/issues/20)
through [#26](https://github.com/starterset/43/issues/26)) are delivered.
F6 and F7 still require integrated acceptance.

[External identifiers](#external-identifiers) cleared the prerequisite for staff S1
([#49](https://github.com/starterset/43/issues/49)).
Follow the [staff redesign](staff-ui-consistency-plan.md) in S1–S7 order within F7.

| S1 work                                                                                 | Depends on                                                                                              |
|-----------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------|
| [#50](https://github.com/starterset/43/issues/50) Authenticated shell and CSS           | Ready                                                                                                   |
| [#51](https://github.com/starterset/43/issues/51) Authentication and sign-out           | [#50](https://github.com/starterset/43/issues/50)                                                       |
| [#52](https://github.com/starterset/43/issues/52) Editor shell and asset initialization | [#50](https://github.com/starterset/43/issues/50)                                                       |
| [#53](https://github.com/starterset/43/issues/53) Agent inquiry views                   | [#50](https://github.com/starterset/43/issues/50)                                                       |
| [#54](https://github.com/starterset/43/issues/54) Unsaved changes safeguard             | [#52](https://github.com/starterset/43/issues/52) and [#53](https://github.com/starterset/43/issues/53) |

## Media delivery

The [approved design](media-images-plan.md) maps technical milestones to user journeys.
Implementation issues #2–18 are complete. The [media spec](https://github.com/starterset/43/issues/1)
remains open for [integrated release verification](https://github.com/starterset/43/issues/19).

| Milestone | Deliverable                                                        | GitHub journeys                                                                                                                                                                                                                                                                                                                                  |
|-----------|--------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| M0        | Record the contract and release prerequisites                      | [#2](https://github.com/starterset/43/issues/2)                                                                                                                                                                                                                                                                                                  |
| M1        | Fresh V1 media storage and bounded processing                      | [#3](https://github.com/starterset/43/issues/3) storage and variants                                                                                                                                                                                                                                                                             |
| M2        | Private previews and publication-aware HTTP delivery               | [#3](https://github.com/starterset/43/issues/3) previews and delivery                                                                                                                                                                                                                                                                            |
| M3        | Atomic cover editing, crop, replacement and deletion               | [#3](https://github.com/starterset/43/issues/3), then [#4](https://github.com/starterset/43/issues/4), [#5](https://github.com/starterset/43/issues/5), [#6](https://github.com/starterset/43/issues/6)                                                                                                                                          |
| M4        | Public DETAIL covers, fallbacks and homepage budget                | [#7](https://github.com/starterset/43/issues/7), [#8](https://github.com/starterset/43/issues/8)                                                                                                                                                                                                                                                 |
| M5        | Inline marker validation, publication rules and snapshot isolation | [#9](https://github.com/starterset/43/issues/9), [#10](https://github.com/starterset/43/issues/10) rules and text paths                                                                                                                                                                                                                          |
| M6        | Inline upload, placement, captions, replacement and recovery       | [#9](https://github.com/starterset/43/issues/9) private upload and source editing, [#11](https://github.com/starterset/43/issues/11), [#12](https://github.com/starterset/43/issues/12), [#13](https://github.com/starterset/43/issues/13), [#14](https://github.com/starterset/43/issues/14), [#15](https://github.com/starterset/43/issues/15) |
| M7        | Public figures, lightbox and integrated release verification       | [#9](https://github.com/starterset/43/issues/9) and [#10](https://github.com/starterset/43/issues/10), then [#16](https://github.com/starterset/43/issues/16), [#17](https://github.com/starterset/43/issues/17), [#18](https://github.com/starterset/43/issues/18), [#19](https://github.com/starterset/43/issues/19)                           |

**Shared upload limits.** Apply the [automatic resizing decision](media-images-plan.md#automatic-resizing)
to M1 processing, M3 cover editing, M4 country fallbacks and M6 inline uploads. At M7 verify the same
4624 × 3472 original across editors, full zoom on editable covers and bounded destination tiles.

### Frontend prerequisite evidence

The [M0 automated checks](verification/frontend.md#frontend-prerequisite-evidence) established the baseline at
`8489a16`. Compare release runs with
the [historical failures](verification/frontend.md#recorded-frontend-test-failures).

### Rendered frontend prerequisite evidence

[F1–F5 passed](verification/frontend.md#rendered-frontend-prerequisite-evidence) at `bd89d52`, clearing M1.

## External identifiers

Accepted on 2026-12-26 ([#27](https://github.com/starterset/43/issues/27)). S1 is
unblocked. [ADR 0005](adr/0005-external-identifiers.md)
and the [contract](CONTRACT.md#external-identifiers) govern public references. The
[development reset](CONTRACT.md#database-baseline) was used once.

### Issue #42 verification evidence

[Evidence](verification/external-identifiers.md#issue-42-verification-evidence)
for [#42](https://github.com/starterset/43/issues/42).
Fresh V1, 963 tests and browser journeys at `90f92ac`.

### Issue #43 verification evidence

[Evidence](verification/external-identifiers.md#issue-43-verification-evidence)
for [#43](https://github.com/starterset/43/issues/43).
Slug regression checks passed. The maintainer accepted #42 browser evidence and waived a post-fix rerun.

### Issue #44 verification evidence

[Evidence](verification/external-identifiers.md#issue-44-verification-evidence)
for [#44](https://github.com/starterset/43/issues/44).
UUID seeder checks and repeat application passed.

### Issue #45 verification evidence

[Evidence](verification/external-identifiers.md#issue-45-verification-evidence)
for [#45](https://github.com/starterset/43/issues/45).
Missing local Turnstile configuration explained the 403. Live stock-verifier success was explicitly
excluded from this milestone and remains unverified. New submissions require JavaScript and server verification.

### Issue #46 verification evidence

[Evidence](verification/external-identifiers.md#issue-46-verification-evidence)
for [#46](https://github.com/starterset/43/issues/46).
Cover and inline media checks at `a9ae9f2`. [#47](https://github.com/starterset/43/issues/47)
and [#48](https://github.com/starterset/43/issues/48) closed later.
Integrated media verification remains open in [#19](https://github.com/starterset/43/issues/19).

## Launch verification

Before F8, record integrated F6 and F7 acceptance, including staff S7. Complete the
[media checks](frontend/README.md#media-evidence-before-f8) and
[Armenia restore rehearsal](BACKLOG.md#armenia-restore-rehearsal) in [#19](https://github.com/starterset/43/issues/19).
Follow the [frontend acceptance checks](frontend/README.md#acceptance) in slice order.

Review all 12 tours with agency specialists. Exercise one direct request and one personalized request through agent
follow-up. Verify metric counts, retention cleanup, notification retries and backup restoration in the selected
Armenia-hosted environment.
