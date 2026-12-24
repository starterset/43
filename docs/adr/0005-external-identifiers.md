# ADR 0005 — Separate external identifiers from database keys

**Status.** Accepted. The [external identifier milestone](../PLAN.md#external-identifiers) precedes staff slice S1.

Sequential database keys in public and staff interfaces make neighboring records predictable and can reveal
creation volumes. Replacing primary keys throughout the database would also change relationships and disrupt
creation-order tie breaking, historical inquiry data and replay.

**Decision.** Keep database keys internal. Give each externally addressable record a separate, immutable
`publicId` generated
with [Java's UUID.randomUUID()](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/UUID.html#randomUUID()).
Persist the random version 4 UUID with non-null and unique constraints. Assign it once at creation, including
for addressable records in the [fresh development baseline](../CONTRACT.md#database-baseline).
Preserve intentional business identifiers such as destination slugs, page keys and tag codes.

Use the external reference wherever an identifier crosses the application boundary, including staff tools,
forms, media markers, browser data and email links. Identify a language edition by its parent's public reference
and the language. Keep the existing submission UUID for confirmation links and a separate public UUID for staff
inquiry links. Retire numeric resource URLs with 404 responses. Redirects
would let callers discover the new reference by trying a sequence of old keys. Existing numeric bookmarks will
stop working.

**Consequences.** The extra column, index and lookup preserve existing foreign keys and the internal identity
used by [ranking](0002-personalization-scoring-and-pricing.md)
and [replay](0004-inquiry-submission-and-notification.md).
Keep public IDs separate from submission keys, session identifiers and attribution identifiers. A known UUID
grants no access. Enforce [staff roles](0003-staff-accounts.md), ownership and publication rules on each
request, consistent
with [OWASP's guidance on object references](https://cheatsheetseries.owasp.org/cheatsheets/Insecure_Direct_Object_Reference_Prevention_Cheat_Sheet.html).
