# AGENTS.md

## Scope and workflow

- Read docs/CONTRACT.md and only the active slice doc. Do not read docs/archive/ or other slice docs unless an ADR
  conflict requires it.
- Use [docs/PRD.md](docs/PRD.md) for product requirements and [docs/PLAN.md](docs/PLAN.md) for slice order,
  dependencies, and acceptance criteria.
- Work on one plan slice at a time. Open only files relevant to the task. List the files you plan to change
  before editing, and keep diffs focused on the slice.
- ADRs in docs/adr/ are binding. If the implementation contradicts one, stop and ask instead of working around it.
- Keep final summaries under 10 lines. Commit only when asked.
- Leave `build/`, `target/`, `.idea/`, `.github/workflows/`, `application-prod.*`, and secrets untouched.

## Build, test, and run

Set `JAVA_HOME` to a JDK 25 installation. Run commands from the repo root using the pinned Gradle wrapper.
On Windows, replace `bash ./gradlew` with `gradlew.bat`.

| Purpose | Command |
| --- | --- |
| Build | `bash ./gradlew build` |
| Run all tests | `bash ./gradlew test` |
| Run one test class | `bash ./gradlew test --tests "am.mghon._43.ApplicationTests"` |
| Run one test method | `bash ./gradlew test --tests "am.mghon._43.ApplicationTests.contextLoads"` |
| Verify after Java changes | `bash ./gradlew testClasses test check` |
| Run the application | `bash ./gradlew bootRun` |

## Stack and package conventions

- Use [build.gradle](build.gradle) as the source of truth for the toolchain, plugins, and dependencies.
  Verify APIs against the configured versions and official docs before using them.
  [Spring Boot 4.2 reference](https://docs.spring.io/spring-boot/4.2/index.html) ·
  [Java SE 25 API](https://docs.oracle.com/en/java/javase/25/docs/api/).
- Ask before adding any dependency, including test dependencies.
- Keep `Application` in `am.mghon._43`. Group code by feature under that root, for example
  `am.mghon._43.inquiry` and `am.mghon._43.catalog`. Keep each feature's controller, service, and repository
  together. Mirror the feature packages in `src/test/java`.
- Use lowercase feature package names and feature-specific class names such as `InquiryController`,
  `InquiryService`, `InquiryRepository`, and `InquiryForm`.

## Code and tests

- Use constructor injection and records for DTOs, including form objects. Apply Jakarta Bean Validation
  constraints to every form and trigger validation on submission.
- Keep controllers focused on HTTP handling. Put business rules in services.
- Create a new versioned Flyway migration for every schema change. Never edit an applied migration.
- Resolve all user-facing UI text, including validation errors, through message bundles in
  `src/main/resources`.
- Write JUnit Jupiter tests with each slice. Use PostgreSQL Testcontainers for database tests, including
  migration coverage for persistence changes. For a bug fix, write a failing regression test first.
- Use descriptive test names such as `shouldRejectSubmissionWhenConsentIsMissing` or use `@DisplayName`.
- Report test output concisely. Include only failures and the details needed to act on them.

## Persistence rules

- Persistence uses Spring Data JPA: `@Entity` classes and repository
  interfaces. Do not use JdbcClient, JdbcTemplate, or EntityManager native
  queries for application data access.
- Prefer derived query methods. For atomic conditional writes (claim, lease,
  mark sent/failed, retention cleanup), use `@Modifying` + `@Query` with JPQL
  and named parameters. Return the affected row count (`int`) and have the
  service interpret `1` as success.
- Never concatenate values into queries. Pass enums, Instants, and UUIDs as
  parameters, not string literals.
- SQL belongs only in Flyway migrations (`src/main/resources/db/migration`).
- If a requirement cannot be expressed in JPQL (e.g. `FOR UPDATE SKIP LOCKED`,
  JSONB operators), stop and ask before using a native query, and put it in a
  repository method annotated `@Query(nativeQuery = true)`, never in a service
  or ad-hoc class.
- Do not add dependencies (jOOQ, Querydsl) without approval.
- Repositories contain data access only. Business rules (transitions,
  retry schedule, role checks) stay in services.

# Tool Usage & MCP Rules

## IDE tools (IntelliJ MCP)

The IntelliJ MCP server is connected. Prefer it over shell commands when the IDE can do the job:

- **Finding code:** use Search / Code Insight for symbols, usages, and type hierarchy instead of grep.
- **IDE & Refactoring:** Always use JetBrains MCP tools (e.g., `search`, `refactoring`, `code_insight`, `analysis`) to
  inspect symbols, find usages, or refactor code. Do NOT use `grep`, `find`, or `sed` in the terminal for code
  navigation.
- **Renames and moves:** use Refactoring tools, not manual edits or sed, so references update correctly.
- **After editing:** run Code Analysis on changed files and fix errors and warnings before finishing.
- **Debugging:** use the Debugger tools when a failure isn't explained by logs or stack traces.
- **Formatting:** use the Formatting tool rather than hand-formatting.
- **Git:** use Version Control / Change List for status and diffs. Do not commit or push unless asked.
- **Shell:** use the terminal only for things the IDE tools don't cover.

## Agent skills

### Issue tracker

Track issues and specs in GitHub Issues for `starterset/43`. See [issue tracking](docs/agents/issue-tracker.md).
When closing a ticket or reconciling completed work, follow
the [closure policy](docs/agents/issue-tracker.md#closing-an-issue).

### Triage labels

Use the five default triage labels. See `docs/agents/triage-labels.md`.

### Domain docs

This project has a single domain context. See `docs/agents/domain.md`.
