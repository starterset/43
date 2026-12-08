# ADR 0004 — Inquiry submission and notification

**Status.** Accepted.

## Submission key

Issue a server-generated random UUID with an issuance timestamp and an HMAC-SHA256 signature. Carry the
token in the form and retain it across validation errors. Validate the signature and accept the token
until 24 hours after issuance. At expiry, prompt the traveler to refresh the form. Bind the displayed
consent notice version to the token so a later notice update cannot change the recorded consent.

Enforce a unique constraint on the submission UUID in PostgreSQL. Commit the inquiry, selected contact,
consent, immutable snapshot, and one pending Lead Notification in a single transaction. Resolve a
concurrent uniqueness conflict against the committed inquiry. Keep the UUID with the inquiry through
retention cleanup.

Compare a valid replay against the committed inquiry using normalized destination, party size, date mode
and dates, traveler name, selected contact method and value, consent notice version, and nullable tour
template ID. Include the selected Level B swap key for each activity and the set of selected extra keys.
Treat historical submissions without Level B selections as having no swaps or extras.

After the [keyed destination increment](../admin-callback-plan.md#4-select-a-callback-destination), write v5
snapshots for new inquiries, with canonical destination identity and the localized label displayed at
submission. Compare identity for v5 and normalized free text for stored v1–v4. Read historic snapshots
through their original version decoders. A stored country label survives later catalog renames and deletes.
Compare Telegram username and Telegram phone as distinct selected methods and normalize their values by
method. Apply current catalog and party-size rules only to new writes. An identical historical replay
uses the committed submission's rules.

Reordering extras returns the original confirmation. Adding or removing an extra, changing a swap,
or changing any other compared field returns HTTP 409. Resolve the replay before live catalog or
questionnaire lookups and before consuming Turnstile. Ignore unselected contacts, consent timestamp,
snapshot version, display order, localized text, rankings, rates, deltas, and calculated prices.
Replays preserve the committed inquiry and its single notification.

## Questionnaire attribution

Store the completed journey's server-session identifier on each new assisted inquiry, including
zero-match referrals, in the submission transaction. Use a nullable, non-unique UUID foreign key
from `inquiry.questionnaire_completion_id` to `questionnaire_journey.opaque_id`. Direct inquiries
leave this field null. Several submission UUIDs can share one completion identifier. Exclude the
completion identifier from replay comparison and preserve the original attribution even when the
current session has a different identifier or none.

## Notification delivery

Use the Lead Notification as a durable outbox row with a unique inquiry foreign key. Make the first
attempt eligible at commit. A scheduled worker atomically leases due pending rows and records the attempt
before sending. It uses finite SMTP timeouts and commits the send outcome separately. On lease expiry,
treat the interrupted attempt as failed and apply the same retry schedule and limit. Accept an outcome
only from the worker holding the current lease.

Delivery starts as pending, moves to in-flight during an attempt, and becomes sent when SMTP accepts it.
After the first four failures, return to pending with the next attempt due in 1 minute, 5 minutes,
30 minutes, and 2 hours, respectively, measured from the recorded failure. After the fifth failure, mark
terminal failure, emit a PII-free operator alert, and stop automatic attempts.

Send the shared inbox a link to the agent-authenticated inquiry detail page. Keep traveler details out of
the email. Delivery state has no effect on inquiry status or queue visibility. If SMTP accepts the message
but the worker fails before recording success, a later attempt can send a duplicate email.

**Rationale.** A database transaction gives retries one inquiry and one outbox row. Independent, bounded
delivery lets travelers submit during an SMTP outage and makes exhausted retries visible to operators.

## Build compatibility

The build pins Spring Boot 4.2.0 and Java 25 and already includes Mail and PostgreSQL persistence.
Spring Boot supports Java 25, documents `JavaMailSender` auto-configuration and finite SMTP timeouts,
and supports scheduled tasks. Use `UUID.randomUUID()` and the JDK's `HmacSHA256` implementation for the
form token. [Spring Boot requirements](https://docs.spring.io/spring-boot/system-requirements.html) ·
[Mail](https://docs.spring.io/spring-boot/reference/io/email.html) ·
[Scheduling](https://docs.spring.io/spring-boot/reference/features/task-execution-and-scheduling.html) ·
[Java UUID](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/UUID.html) ·
[Java MAC](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/javax/crypto/Mac.html)
