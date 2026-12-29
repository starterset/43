# Running the application

Use JDK 25 and a PostgreSQL database that meets the [baseline requirements](CONTRACT.md#database-baseline). Set
`SPRING_DATASOURCE_URL`
(for example, `jdbc:postgresql://localhost:5432/tours`),
`SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` in the
application and operator environments. Flyway runs at startup.
For local development, start the web app with `bash ./gradlew bootRun`.

The datasource role must be able to create Flyway's history table and application
objects in the `public` schema. As a database owner, grant the configured
`SPRING_DATASOURCE_USERNAME` role the required schema privileges (the default role is `admin`):

```sql
GRANT USAGE, CREATE ON SCHEMA public TO admin;
```

If that role cannot install PostgreSQL extensions, have a database owner install
`btree_gist` in the target database before starting the application:

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;
```

## Staff account operations

Build the runnable JAR with `bash ./gradlew bootJar`. Run the commands below
from a terminal with the database settings above. Restrict access to the
operator environment and its database credentials to the designated operator.

```sh
java -jar build/libs/43-0.0.1-SNAPSHOT.jar staff provision LOGIN editor agent
java -jar build/libs/43-0.0.1-SNAPSHOT.jar staff assign-roles LOGIN agent
java -jar build/libs/43-0.0.1-SNAPSHOT.jar staff reset-password LOGIN
java -jar build/libs/43-0.0.1-SNAPSHOT.jar staff disable LOGIN
```

Provisioning and password reset read the password from a hidden terminal prompt.
Supply one or both roles to provision an account or replace its grants.
Staff sign in at `/staff/login`.

## Local frontend assets

The compiled Tailwind stylesheet and HTMX are packaged in the JAR. Use [tools/build-css.sh](../tools/build-css.sh)
from the repository root:

- `bash tools/build-css.sh` — rebuilds `src/main/resources/static/assets/tailwind.css` using pinned
  `tailwindcss@4.3.5` and `@tailwindcss/cli@4.3.5`, verifies two-pass byte parity, and caches packages under
  `.gradle/tailwind-4.3.5` (override with `TAILWIND_CACHE_DIR`).
- `bash tools/build-css.sh --check` — verifies two-pass determinism and byte-for-byte freshness against the checked-in
  CSS without modifying files (also enforced in CI).
- `bash tools/build-css.sh --with-htmx` — also refreshes pinned `htmx.org@2.0.11` and the Tailwind/HTMX `LICENSE`
  files.

## Shared navigation checks

In Armenian, English, and Russian, tab through the shared shell and activate the
skip link. Check that focus stays visible when the header is sticky and that the
page reflows at 320 CSS pixels and with text enlarged to 200%. Check the compact
header with reduced motion enabled and follow the navigation with JavaScript disabled.
