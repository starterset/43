# Running the Foundation slice

Use JDK 25 and an empty PostgreSQL database. Set `SPRING_DATASOURCE_URL`
(for example, `jdbc:postgresql://localhost:5432/tours`),
`SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` in the
application and operator environments. Flyway installs the baseline at startup.
No environment holds real data. V1–V24 are retired with no data migration and
remain in Git history. See the [baseline migration plan](baseline-migration-plan.md).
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

## Initial editorial content

Production ships without default tours, editorial tags, or questionnaire content.
The baseline provides the fixed pace tags. The questionnaire stays unavailable
until editors create the needed tags, questions, options, mappings, and weights,
then reopen a valid definition. There is no bootstrap command or bundled definition
file. Default questionnaire content exists only as a test fixture.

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

The compiled Tailwind stylesheet and HTMX are packaged in the JAR. Run this
command from the repository root to regenerate them with the pinned packages.
Tailwind scans templates relative to the checked-in input. The command builds
twice and compares the CSS byte for byte before copying it into the assets.

```sh
(
    set -eu
    asset_dir="$(mktemp -d)"
    trap 'rm -rf "$asset_dir"' EXIT
    npm install --prefix "$asset_dir" --no-audit --no-fund \
        tailwindcss@4.3.5 @tailwindcss/cli@4.3.5 htmx.org@2.0.11

    assets=src/main/resources/static/assets
    tailwind_cli="$asset_dir/node_modules/.bin/tailwindcss"
    tailwind_input=src/main/frontend/tailwind.input.css
    export NODE_PATH="$asset_dir/node_modules"
    "$tailwind_cli" --input "$tailwind_input" --output "$asset_dir/tailwind-first.css" --minify
    "$tailwind_cli" --input "$tailwind_input" --output "$asset_dir/tailwind-second.css" --minify
    cmp "$asset_dir/tailwind-first.css" "$asset_dir/tailwind-second.css"

    cp "$asset_dir/tailwind-first.css" "$assets/tailwind.css"
    cp "$asset_dir/node_modules/htmx.org/dist/htmx.min.js" "$assets/"
    cp "$asset_dir/node_modules/htmx.org/LICENSE" "$assets/htmx.LICENSE"
    cp "$asset_dir/node_modules/tailwindcss/LICENSE" "$assets/tailwind.LICENSE"
)
```

### Rich-text assets

The [rich-text increment](admin-callback-plan.md#9-add-rich-text-for-blog-bodies) has approval for
Quill 2.0.3 (BSD-3-Clause) and a direct jsoup dependency (MIT). Vendor the pinned Quill script,
Snow stylesheet, license, and bundled notices under `src/main/resources/static/assets`.
Load the editor locally on staff forms with rich fields. Record the pinned jsoup version in
`build.gradle` when implementing the increment.

## Shared navigation checks

In Armenian, English, and Russian, tab through the shared shell and activate the
skip link. Check that focus stays visible when the header is sticky and that the
page reflows at 320 CSS pixels and with text enlarged to 200%. Check the compact
header with reduced motion enabled and follow the navigation with JavaScript disabled.
