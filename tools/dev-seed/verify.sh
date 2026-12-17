#!/bin/sh

set -eu

fail() {
    printf 'verify.sh: %s\n' "$1" >&2
    exit 1
}

: "${SEED_LOGIN:?Set SEED_LOGIN to an enabled editor login.}"
[ -t 0 ] || fail "Run this manual verification from an interactive terminal."
command -v curl >/dev/null 2>&1 || fail "curl is required."
command -v python3 >/dev/null 2>&1 || fail "Python 3.11 or newer is required."

SEEDER=tools/dev-seed/seed.py
[ -f "$SEEDER" ] || fail "Run this script from the repository root."
BASE_URL=${BASE_URL:-http://localhost:8080}
BASE_URL=${BASE_URL%/}

if ! python3 - "$BASE_URL" <<'PY'
import sys
from urllib.parse import urlsplit

if sys.version_info < (3, 11):
    sys.exit(1)
try:
    parsed = urlsplit(sys.argv[1])
    parsed.port
except ValueError:
    sys.exit(1)
if (parsed.scheme not in {"http", "https"} or parsed.hostname not in {"localhost", "127.0.0.1"}
        or parsed.username is not None or parsed.password is not None or parsed.query or parsed.fragment):
    sys.exit(1)
PY
then
    fail "Python 3.11+ and a local HTTP(S) base URL without credentials/query/fragment are required."
fi

run_seed() {
    if [ -n "${SEED_PASSWORD_ENV:-}" ]; then
        python3 "$SEEDER" --base-url "$BASE_URL" --login "$SEED_LOGIN" \
            --password-env "$SEED_PASSWORD_ENV" "$1"
    else
        python3 "$SEEDER" --base-url "$BASE_URL" --login "$SEED_LOGIN" "$1"
    fi
}

printf '%s\n' 'Running read-only check...'
run_seed check
printf '%s\n' 'Running read-only plan...'
run_seed plan

printf 'The next two commands write/update marked fictional fixtures on %s. Type yes to continue: ' "$BASE_URL"
IFS= read -r consent || fail "No confirmation received."
[ "$consent" = yes ] || fail "Cancelled; no apply was run."

printf '%s\n' 'Running first apply...'
run_seed apply
printf '%s\n' 'Running second apply...'
second_output=$(run_seed apply) || fail "Second apply failed."
printf '%s\n' "$second_output"

if ! printf '%s\n' "$second_output" | python3 -c '
import re
import sys

text = sys.stdin.read()
required = (
    "Created services: 0; blog articles: 0.",
    "Created questions: 0; options: 0; mappings: 0; weights: 0; updated marked items: 0.",
)
if any(line not in text.splitlines() for line in required):
    sys.exit(1)
for line in text.splitlines():
    if re.match(r"\s*(?:missing|create)(?::|\s)", line) or "assignment missing" in line:
        sys.exit(1)
    for current, expected in re.findall(r"\b(?:rates|options) (\d+)/(\d+) seeded", line):
        if current != expected:
            sys.exit(1)
'
then
    fail "Second apply did not report zero counted creations or its pre-write plan still has missing/incomplete fixtures."
fi
printf '%s\n' 'Second apply: reported service/blog/questionnaire creations are zero; pre-write plan has no missing/incomplete fixture entries.'
printf '%s\n' 'Note: the CLI does not print separate catalog creation totals; the plan states above are the available catalog check.'

check_http_200() {
    path=$1
    status=$(curl -sS -L --max-redirs 5 -o /dev/null -w '%{http_code}' "$BASE_URL$path") \
        || fail "Could not request $path."
    [ "$status" = 200 ] || fail "GET $path returned HTTP $status, expected 200."
    printf 'GET %s: HTTP 200\n' "$path"
}

check_http_200 /
check_http_200 /tours
check_http_200 /services
check_http_200 /blog
check_http_200 /questionnaire

tour_list=$(curl -fsS "$BASE_URL/tours/all") || fail "Could not load the public tours list."
tour_id=$(printf '%s' "$tour_list" | python3 -c '
from html.parser import HTMLParser
import re
import sys

titles = {
    "Արարատի լեռնային ուղին",
    "Ararat ridge trail",
    "Тропа хребта Арарат",
}

class TourLinks(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.active = False
        self.href = ""
        self.text = []
        self.matches = set()

    def handle_starttag(self, tag, attrs):
        if tag.lower() == "a" and not self.active:
            self.active = True
            self.href = dict(attrs).get("href") or ""
            self.text = []

    def handle_data(self, data):
        if self.active:
            self.text.append(data)

    def handle_endtag(self, tag):
        if tag.lower() == "a" and self.active:
            match = re.fullmatch(r"/tours/(\d+)", self.href)
            if match and "".join(self.text).strip() in titles:
                self.matches.add(match.group(1))
            self.active = False

parser = TourLinks()
parser.feed(sys.stdin.read())
if len(parser.matches) != 1:
    sys.exit(1)
print(next(iter(parser.matches)))
') || fail "Could not uniquely locate the Level B fixture from the public tours list."

price_url="$BASE_URL/tours/$tour_id/price?month=2027-05"
price_status=$(curl -sS -o /dev/null -w '%{http_code}' "$price_url") \
    || fail "Could not request the Level B price endpoint."
[ "$price_status" = 200 ] || fail "Level B price endpoint returned HTTP $price_status, expected 200."
price_body=$(curl -fsS "$price_url") || fail "Could not read the Level B price fragment."
if ! printf '%s' "$price_body" | python3 -c '
from html.parser import HTMLParser
import sys

class Text(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.values = []

    def handle_data(self, data):
        self.values.append(data)

parser = Text()
parser.feed(sys.stdin.read())
digits = "".join(character for value in parser.values for character in value if character.isdigit())
if "100000" not in digits:
    sys.exit(1)
'
then
    fail "Level B price fragment did not show the expected 100000 AMD May base rate."
fi
printf '%s\n' "GET /tours/$tour_id/price?month=2027-05: HTTP 200; base rate 100000 AMD confirmed."
printf '%s\n' 'Fixture case: 4 travelers, 100000 AMD base, -15000 swap, +7002 extra; expected total 92002 AMD and 23001 AMD per person.'
printf '%s\n' 'HTTP limitation: this endpoint accepts only date/month and does not expose traveler/option-adjusted totals; the adjusted figures are not verified over HTTP.'
printf '%s\n' 'Removal was not run; review the marker-safe remove command in README.md separately if cleanup is desired.'