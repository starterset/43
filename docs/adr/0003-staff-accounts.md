# ADR 0003 — Operator-managed staff accounts

**Status.** Accepted.

**Decision.** A designated agency operator uses a restricted administrative command to provision staff, assign roles, reset passwords, and disable accounts. This also provisions the first account. Read passwords through a hidden prompt and store only the password hash.

The foundation migration creates `staff_account` with a stable primary key, a unique login, a password hash, and an enabled flag. All four fields are required. Each account has one or both roles. Store grants in `staff_account_role` with a foreign key to the account, a role constrained to editor or agent, and a primary key on the pair. Create an account and its grants in one transaction.

**Editorial attribution and deletion.** On creation, record the authenticated account as the creator of
each tour, destination, service, and article. Preserve its identity after disablement or a role change.
Historical creators without a reliable account remain unknown. Any enabled editor, including a dual-role
account, may confirm eligible deletions. Agent-only accounts receive HTTP 403, including former editors
who created the record. Creation history grants no separate staff role.

**Rationale.** The same specialist may publish tours and handle inquiries. Authorize each staff action by its required role. Both roles grant access to the shared landing page, and their permissions combine for a dual-role account. Disabling an account denies staff access and preserves its identity for inquiry assignments.
