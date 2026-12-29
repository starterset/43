# Coding standards (review judgement calls)

Read during `/code-review` (Standards axis). Write-time architecture, JPA, and Flyway rules live in
[AGENTS.md](AGENTS.md); mechanical template, CSS, and message-key checks live in `MessageBundleTests`,
`StaffLayoutContractTests`, and CI.

- **Service-owned shared view models:** Reuse shared view-model records (such as `LanguageEditionSummary`) across
  editorial features instead of duplicating per-feature records with divergent field order. Load edition summaries and
  sub-resource counts inside the service transaction rather than adding extra repository queries in controllers.
- **Clean Thymeleaf fragment boundaries:** Parameterize shared fragments in `templates/staff/fragments.html`
  (for example `showCreator`, banner `role`, explicit breadcrumb items) instead of duplicating fragments, hardcoding
  feature URLs, or relying on ambient model attributes.
- **Remove dead state with migrations:** When migrating a template to shared fragments or renaming keys, remove unused
  controller model attributes, obsolete helper queries, duplicate CSS rules, and orphaned message keys in the same
  change.
- **Assert complete rendered structures in UI tests:** Assert full ordered sequences (such as the complete breadcrumb
  trail, rail sections, and action groups) rather than isolated substrings that can hide duplicate self-links or
  inapplicable metadata.
- **Glossary and key-namespace alignment:** Match user-facing labels to [GLOSSARY.md](GLOSSARY.md) (for example
  `Language editions`, not `Service sections` or `Tour sections`). Place shared media validation keys under
  `editor.media.*` and reserve `editor.cover.*` for cover-specific copy.
- **Focused diffs:** Keep unrelated test-stability or cleanup edits out of feature commits; split them into their own
  change.
