"""Safe CLI for the development content seeder (catalog, content, and questionnaire Stages 2–4)."""

import argparse
import getpass
import json
import os
import sys
from pathlib import Path
from urllib.parse import urlsplit

from catalog_adapter import (CatalogAdapterError, apply_catalog, load_fixtures,
                             print_plan, read_catalog)
from content_adapter import (ContentAdapterError, apply_content, load_content_fixtures,
                             print_content_plan, read_content, remove_content)
from form_parser import parse_forms, summarize_editor_page
from http_client import HttpClient, HttpClientError, HttpResponse
from questionnaire_adapter import (QuestionnaireAdapterError, apply_questionnaire,
                                   load_questionnaire_fixtures, print_questionnaire_plan,
                                   questionnaire_collisions, read_questionnaire,
                                   remove_questionnaire)

DEFAULT_BASE_URL = "http://localhost:8080"
LOCAL_HOSTS = frozenset({"localhost", "127.0.0.1"})
EDITOR_LISTS = (
    ("tags", "/staff/editor/tags"),
    ("regions", "/staff/editor/destinations"),
    ("tours", "/staff/editor/tours"),
    ("services", "/staff/editor/services"),
    ("articles", "/staff/editor/blog"),
    ("pages", "/staff/editor/pages"),
    ("questions", "/staff/editor/questionnaire"),
)


class SeedError(Exception):
    pass


class SafeArgumentParser(argparse.ArgumentParser):
    def error(self, message: str) -> None:
        self.print_usage(sys.stderr)
        self.exit(2, "Error: invalid command-line arguments; see --help.\n")


def argument_parser() -> argparse.ArgumentParser:
    parser = SafeArgumentParser(
        description="Development seeder client (catalog, content, and questionnaire Stages 2–4).")
    parser.add_argument("--base-url", default=DEFAULT_BASE_URL, help="Application URL (default: %(default)s).")
    parser.add_argument("--login", help="Existing staff login name.")
    parser.add_argument("--password-env", help="Read the password from this environment variable.")
    parser.add_argument("--yes-i-am-sure", action="store_true",
                        help="Confirm a non-local write-capable operation.")
    parser.add_argument("command", choices=("check", "plan", "apply", "remove"))
    return parser


def load_allowed_hosts() -> set[str]:
    path = Path(__file__).with_name("envs.json")
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        hosts = data["allowed_hosts"]
        if not isinstance(hosts, list) or not all(isinstance(host, str) for host in hosts):
            raise ValueError
    except (OSError, KeyError, TypeError, ValueError, json.JSONDecodeError):
        raise SeedError("The local host allowlist is missing or invalid.") from None
    return {host.strip().lower().rstrip(".") for host in hosts if host.strip()}


def host_for(base_url: str) -> str:
    try:
        parsed = urlsplit(base_url)
    except ValueError:
        raise SeedError("Use a valid HTTP(S) application URL.") from None
    if (parsed.scheme.lower() not in {"http", "https"} or not parsed.hostname
            or parsed.username is not None or parsed.password is not None
            or parsed.query or parsed.fragment):
        raise SeedError("Use an HTTP(S) application URL without credentials, a query, or a fragment.")
    try:
        parsed.port
    except ValueError:
        raise SeedError("The application URL has an invalid port.") from None
    return parsed.hostname.lower().rstrip(".")


def require_write_confirmation(host: str, allowed_hosts: set[str], confirmed: bool) -> bool:
    """Require an allowlisted host and confirmation for every non-local write target."""
    if host not in allowed_hosts:
        raise SeedError(f"Writes to host {host} are blocked because it is not in the host allowlist.")
    external = host not in LOCAL_HOSTS
    if external and not confirmed:
        raise SeedError(f"Writes to non-local host {host} require --yes-i-am-sure.")
    return external


def get_password(password_env: str | None) -> str:
    if password_env:
        password = os.environ.get(password_env)
        if not password:
            raise SeedError(f"Password environment variable {password_env} is unset or empty.")
        return password
    try:
        password = getpass.getpass("Staff password: ")
    except (EOFError, KeyboardInterrupt):
        raise SeedError("No password was provided.") from None
    if not password:
        raise SeedError("No password was provided.")
    return password


def _response_ok(response: HttpResponse) -> bool:
    return 200 <= response.status < 300


def _login(client: HttpClient, login: str, password: str) -> None:
    response = client.get("/staff/login")
    if not _response_ok(response) or client.path(response.url) != client.path("/staff/login"):
        raise SeedError("Could not load the staff login form.")

    forms = parse_forms(response.text())
    form = next((candidate for candidate in forms
                 if candidate.method == "post"
                 and client.path(candidate.action or response.url) == client.path("/staff/login")), None)
    if form is None or not form.has_input("username") or not form.has_input("password"):
        raise SeedError("The staff login form did not match the application login template.")
    if form.csrf_token() is None:
        raise SeedError("The staff login form did not contain its CSRF token; no login was submitted.")

    fields = form.hidden_fields()
    fields.extend((("username", login), ("password", password)))
    submitted = client.post_form(form.action or response.url, fields)
    if not _response_ok(submitted) or client.path(submitted.url) == client.path("/staff/login"):
        raise SeedError("Sign-in failed; verify the staff account and credentials.")


def _editor_access(client: HttpClient) -> HttpResponse:
    response = client.get("/staff/editor/tags")
    if not _response_ok(response) or client.path(response.url) != client.path("/staff/editor/tags"):
        raise SeedError(
            "Sign-in completed, but editor access was not confirmed; an enabled editor account is required.")
    return response


def scan_editor_lists(client: HttpClient, first_response: HttpResponse | None = None):
    summaries = []
    for name, route in EDITOR_LISTS:
        response = first_response if route == "/staff/editor/tags" and first_response is not None else client.get(route)
        if not _response_ok(response) or client.path(response.url) != client.path(route):
            raise SeedError(f"Could not read the {name} editor listing (HTTP {response.status}).")
        summaries.append((name, summarize_editor_page(response.text())))
    return summaries


def print_scan(summaries, heading: str) -> None:
    print(heading)
    for name, summary in summaries:
        if name == "pages":
            quantity = f"{summary.fixed_page_keys} fixed page identities visible"
        else:
            quantity = f"{summary.listed_items} listed"
        print(f"  {name}: {quantity}.")


def run_read_only(command: str, args: argparse.Namespace) -> None:
    if not args.login:
        raise SeedError(f"{command} requires --login.")
    client = HttpClient(args.base_url)
    password = get_password(args.password_env)
    _login(client, args.login, password)
    first_page = _editor_access(client)
    summaries = scan_editor_lists(client, first_page)
    if command == "check":
        print("Connection: OK; sign-in: OK; editor access: confirmed.")
        print_scan(summaries, "Visible editor listing scan:")
        print(
            "Note: the scan covers visible list pages only; it does not inspect every translation or nested destination.")
        print("Scope: catalog, content, and questionnaire fixtures (Stages 2–4); catalog cleanup is not implemented.")
    else:
        print_scan(summaries, "Read-only plan inventory:")
        fixture = load_fixtures()
        inventory = read_catalog(client)
        print_plan(fixture, inventory)
        content_fixture = load_content_fixtures()
        content_inventory = read_content(client)
        print_content_plan(content_fixture, content_inventory)
        questionnaire_fixture = load_questionnaire_fixtures()
        questionnaire_inventory = read_questionnaire(client, inventory)
        print_questionnaire_plan(questionnaire_fixture, questionnaire_inventory, fixture, inventory)
        print("About/Contacts are fixed and will be retained by remove.")
        print("Catalog cleanup is not implemented; referenced catalog records are never force-deleted.")


def run_apply(args: argparse.Namespace, allowed_hosts: set[str]) -> None:
    host = host_for(args.base_url)
    external = require_write_confirmation(host, allowed_hosts, args.yes_i_am_sure)
    if not args.login:
        raise SeedError("apply requires --login.")
    client = HttpClient(args.base_url)
    password = get_password(args.password_env)
    _login(client, args.login, password)
    first_page = _editor_access(client)
    summaries = scan_editor_lists(client, first_page)
    print(f"Target host: {host}")
    print_scan(summaries, "Current visible catalog counts:")
    fixture = load_fixtures()
    inventory = read_catalog(client)
    collisions = print_plan(fixture, inventory)
    if any(collision.get("blocking") for collision in collisions):
        raise SeedError("Catalog identity collisions were found; no catalog writes were sent.")
    questionnaire_fixture = load_questionnaire_fixtures()
    questionnaire_inventory = read_questionnaire(client, inventory)
    questionnaire_conflicts = print_questionnaire_plan(questionnaire_fixture, questionnaire_inventory,
                                                       fixture, inventory)
    if any(collision.get("blocking") for collision in questionnaire_conflicts):
        raise SeedError("Questionnaire identity conflicts were found; no catalog or content writes were sent.")
    content_fixture = load_content_fixtures()
    content_inventory = read_content(client)
    content_collisions = print_content_plan(content_fixture, content_inventory)
    if any(collision.get("blocking") for collision in content_collisions):
        raise SeedError("Stage 3 content identity collisions were found; no writes were sent.")
    apply_catalog(client, fixture, inventory)
    print("Catalog apply complete.")
    content_inventory = read_content(client)
    content_collisions = print_content_plan(content_fixture, content_inventory)
    if any(collision.get("blocking") for collision in content_collisions):
        raise SeedError(
            "Stage 3 content identity collisions appeared after catalog apply; no content writes were sent.")
    result = apply_content(client, content_fixture, content_inventory)
    print("Stage 3 content apply complete.")
    print(f"  Created services: {result['services_created']}; blog articles: {result['articles_created']}.")
    fresh_catalog = read_catalog(client)
    fresh_questionnaire = read_questionnaire(client, fresh_catalog)
    fresh_conflicts = questionnaire_collisions(questionnaire_fixture, fresh_questionnaire, fresh_catalog)
    if any(collision.get("blocking") for collision in fresh_conflicts):
        raise SeedError("Questionnaire conflicts appeared after the content stages; no questionnaire writes were sent.")
    questionnaire_result = apply_questionnaire(client, questionnaire_fixture, fixture, fresh_catalog)
    if questionnaire_result["definition_reopened"]:
        print("Stage 4 questionnaire apply complete; definition validation and reopen succeeded.")
    else:
        print("Stage 4 questionnaire apply complete; definition was already available, so no reopen was needed.")
    print(f"  Created questions: {questionnaire_result['questions_created']}; "
          f"options: {questionnaire_result['options_created']}; "
          f"mappings: {questionnaire_result['mappings_created']}; "
          f"weights: {questionnaire_result['weights_created']}; "
          f"updated items: {questionnaire_result['items_updated']}.")
    print("  About/Contacts are published in HY/EN/RU.")
    if external:
        print(f"Confirmed non-local target: {host}.")


def run_remove(args: argparse.Namespace, allowed_hosts: set[str]) -> None:
    host = host_for(args.base_url)
    external = require_write_confirmation(host, allowed_hosts, args.yes_i_am_sure)
    if not args.login:
        raise SeedError("remove requires --login.")
    client = HttpClient(args.base_url)
    password = get_password(args.password_env)
    _login(client, args.login, password)
    first_page = _editor_access(client)
    summaries = scan_editor_lists(client, first_page)
    print(f"Target host: {host}")
    print_scan(summaries, "Current visible catalog counts:")
    catalog_fixture = load_fixtures()
    catalog_inventory = read_catalog(client)
    questionnaire_fixture = load_questionnaire_fixtures()
    questionnaire_result = remove_questionnaire(client, questionnaire_fixture,
                                                catalog_fixture, catalog_inventory)
    print(f"Removed questionnaire questions: {len(questionnaire_result['removed_questions'])}.")
    for key in questionnaire_result["retained_questions"]:
        print(f"  Retained questionnaire question: {key}.")
    for item in questionnaire_result["retained_catalog_items"]:
        reasons = ", ".join(item["reasons"])
        print(f"  Retained catalog tag blocked by retained references: {item['code']} ({reasons}).")
    print("Global questionnaire scoring weights are preserved; catalog cleanup is not performed.")
    content_fixture = load_content_fixtures()
    content_inventory = read_content(client)
    print_content_plan(content_fixture, content_inventory)
    result = remove_content(client, content_fixture, content_inventory)
    print(f"Removed Stage 3 content: {len(result['removed_articles'])} blog article(s), "
          f"{len(result['removed_services'])} service(s).")
    for item in result["retained_articles"]:
        print(f"  Retained blog article: {item}.")
    for item in result["retained_services"]:
        print(f"  Retained service: {item}.")
    for key in result["retained_pages"]:
        print(f"  Retained fixed page content: {key} (no deletion route exists).")
    print("Seeded catalog records are not deleted by this stage; references are never bypassed.")
    if external:
        print(f"Confirmed non-local target: {host}.")


def main(argv: list[str] | None = None) -> int:
    parser = argument_parser()
    args = parser.parse_args(argv)
    try:
        allowed_hosts = load_allowed_hosts()
        host_for(args.base_url)
        if args.command == "apply":
            run_apply(args, allowed_hosts)
            return 0
        if args.command == "remove":
            run_remove(args, allowed_hosts)
            return 0
        run_read_only(args.command, args)
        return 0
    except (SeedError, HttpClientError, CatalogAdapterError, ContentAdapterError,
            QuestionnaireAdapterError) as error:
        print(f"Error: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
