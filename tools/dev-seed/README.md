# Development content seeder

This is a standalone Python HTTP client for the running application. It creates or updates fictional Stage 2–4 fixtures
through the staff editor; it does not access the database directly. Run it against a disposable local
database first and review the plan before any write.

## Prerequisites and account

- Python 3.11 or newer; the seeder itself uses only the Python standard library.
- A running application with its database configured. The default application URL is `http://localhost:8080`.
- An enabled staff account with the editor role. An agent role is not needed unless you separately want to test agent
  workflows; editor access alone is sufficient for seeding.
- `curl` and a POSIX `/bin/sh` for `verify.sh`.

For safer attribution and cleanup, provision a dedicated seeding login and disable it after use. The existing command
is:

```sh
java -jar build/libs/43-0.0.1-SNAPSHOT.jar staff provision LOGIN editor
```

Replace `LOGIN` with the dedicated account name. Keep the account enabled only while you need it.

Never put the password in an argument, a script, a config file, or this repository. By default the CLI asks for it using
a hidden prompt. To use a password already supplied securely through the environment, pass the *environment variable
name* with `--password-env`; do not place the password itself in a command. For example, the commands below expect
`DEV_SEED_PASSWORD` to have been populated by your environment or secret manager. If it is unset, the seeder fails
without displaying a value.

## CLI and safe local use

Actual syntax (global options precede the command):

```text
python3 tools/dev-seed/seed.py [--base-url URL] [--login LOGIN] [--password-env VARIABLE]
    [--yes-i-am-sure] {check,plan,apply,remove}
```

`--login` is required for every command. `check` confirms sign-in and editor access and scans visible editor lists;
`plan` reads fixture inventories and reports creates, skips, updates, and collisions without submitting writes. The
scan in `check` covers visible list pages only; it does not inspect every translation or nested destination.
`apply` preflights identity conflicts, prints the target host and current visible counts, then writes the fixture
workflows. `remove` is a separate, destructive operation—review its output and current state first.

For the default local app, a safe sequence is:

```sh
SEED_LOGIN=dev-seeder
BASE_URL=http://localhost:8080
python3 tools/dev-seed/seed.py --base-url "$BASE_URL" --login "$SEED_LOGIN" --password-env DEV_SEED_PASSWORD check
python3 tools/dev-seed/seed.py --base-url "$BASE_URL" --login "$SEED_LOGIN" --password-env DEV_SEED_PASSWORD plan
python3 tools/dev-seed/seed.py --base-url "$BASE_URL" --login "$SEED_LOGIN" --password-env DEV_SEED_PASSWORD apply
```

If `--password-env` is omitted, each command prompts for the password without echoing it. Local writes to the initial
`localhost` and `127.0.0.1` hosts do not require `--yes-i-am-sure`. `verify.sh` is also available for an interactive
local run; it performs `check`, read-only `plan`, asks before writing, applies twice, then checks public routes.

## Staging and host safeguards

`tools/dev-seed/envs.json` initially contains only the hostnames `localhost` and `127.0.0.1` (hostnames only, no scheme
or port). Before any staging write, deliberately add the exact approved staging hostname to that file. A write to any
non-local hostname still requires `--yes-i-am-sure`, even after it has been allowlisted; an unlisted hostname is
blocked.
The flag is required for `apply` and `remove` on a non-local host, not for read-only `check` or `plan`.

Replace `staging.example.test` below with the hostname approved for your staging environment, and add that hostname to
`envs.json` before the write:

```sh
STAGING_URL=https://staging.example.test
python3 tools/dev-seed/seed.py --base-url "$STAGING_URL" --login "$SEED_LOGIN" --password-env DEV_SEED_PASSWORD plan
python3 tools/dev-seed/seed.py --base-url "$STAGING_URL" --login "$SEED_LOGIN" --password-env DEV_SEED_PASSWORD --yes-i-am-sure apply
# Only after reviewing what remains and explicitly deciding to clean it up:
python3 tools/dev-seed/seed.py --base-url "$STAGING_URL" --login "$SEED_LOGIN" --password-env DEV_SEED_PASSWORD --yes-i-am-sure remove
```

Never target production or add a production hostname to the allowlist. No production hostname is shipped in the initial
allowlist. The tool has no separate way to distinguish production from staging: a hostname deliberately allowlisted
with the non-local confirmation flag can be written to, so the production prohibition is an operator restriction, not
a hostname-based production detector. `verify.sh` rejects non-local URLs and does not add the confirmation flag.

## Reset, fixture content, and limits

- For a complete reset, recreate a disposable database using your normal environment procedure. `remove` is not a full
  reset: it deletes only matching fixture questionnaire questions and Stage 3 services/blog articles through the
  application's confirmation forms. It does not delete catalog tags, destinations, tours, rates, or options.
- Fixed About/Contacts identities cannot be deleted; their content is retained. Global questionnaire scoring weights
  are preserved. Fixture services/articles blocked by application references and questionnaire tags still referenced by
  preserved weights, mappings, or tour assignments are reported as retained; nothing is force-deleted.
- The fixtures are fictional placeholder copy in HY/EN/RU and require native-speaker review. They are not the 12 launch
  tours requiring external sign-off. No cover images are created.
- `apply` is idempotent for fixture identities. It preflights duplicate identities, incompatible categories, status
  transitions, and scoring conflicts, and updates records with matching identities to match the fixture. The CLI reports
  created service/blog/questionnaire counts, but does not print a separate
  catalog creation count; inspect its plan states for catalog tags, destinations, tours, rates, options, and
  assignments.
- The public price fragment is `GET /tours/{id}/price` with `date=YYYY-MM-DD` or `month=YYYY-MM`. It returns only a
  seasonal base estimate. It does not accept traveler count or option selections, so the Level B adjusted total and
  per-person amount cannot be verified through that HTTP endpoint.

## Local manual verification

With the local application running and an editor login ready, invoke the aid explicitly from the repository root:

```sh
SEED_LOGIN=dev-seeder SEED_PASSWORD_ENV=DEV_SEED_PASSWORD sh tools/dev-seed/verify.sh
```

The password variable must already be set securely; omit `SEED_PASSWORD_ENV` to get hidden prompts. The script requires
an interactive terminal, asks for a literal `yes` before its two applies, never runs `remove`, suppresses public-page
response bodies, and is restricted to `localhost` or `127.0.0.1`. It checks final HTTP 200 responses for `/`, `/tours`,
`/services`, `/blog`, and `/questionnaire` (following redirects), then checks the Level B tour's May 2027 base price.
The endpoint exposes only the base 100,000 AMD rate; the fixture case is four travelers, a 100,000 AMD base, a −15,000
swap and +7,002 extra, for 92,002 AMD total and 23,001 AMD per person. The adjusted figures cannot be verified through
the current public HTTP interface; the script reports this gap rather than guessing an endpoint or parameters.