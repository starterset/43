# Running the Foundation slice

Use JDK 25 and an existing PostgreSQL database. Set `SPRING_DATASOURCE_URL`
(for example, `jdbc:postgresql://localhost:5432/tours`),
`SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` in the
application and operator environments. Flyway runs the migration at startup.
For local development, start the web app with `bash ./gradlew bootRun`.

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

The compiled Tailwind stylesheet and HTMX are packaged in the JAR. To
regenerate them from the repository root, use the pinned upstream packages.

```sh
asset_dir="$(mktemp -d)"
npm install --prefix "$asset_dir" --no-audit --no-fund \
    tailwindcss@4.3.5 @tailwindcss/cli@4.3.5 htmx.org@2.0.11
assets=src/main/resources/static/assets
cp "$asset_dir/node_modules/htmx.org/dist/htmx.min.js" "$assets/"
cp "$asset_dir/node_modules/htmx.org/LICENSE" "$assets/htmx.LICENSE"
cp "$asset_dir/node_modules/tailwindcss/LICENSE" "$assets/tailwind.LICENSE"
printf '@import "tailwindcss" source(none);\n@source "%s/src/main/resources/templates";\n' "$PWD" \
    > "$asset_dir/tailwind.input.css"
"$asset_dir/node_modules/.bin/tailwindcss" --input "$asset_dir/tailwind.input.css" \
    --output "$assets/tailwind.css" --minify
```
