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

Compare a valid replay with the original normalized submission fields, selected contact method and value,
and consent notice version. An identical replay returns the original confirmation. A changed payload
returns HTTP 409 without changing the inquiry or queuing another notification. Ignore unselected contact
values and the server-generated consent timestamp when comparing submissions.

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
