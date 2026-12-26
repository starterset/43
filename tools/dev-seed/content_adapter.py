"""Stage 3 fixture planning and browser-like service, blog, and page workflows."""

import json
import re
from html.parser import HTMLParser
from pathlib import Path

from catalog_adapter import (EDITOR_ROOT, LANGUAGES, UUID4_PATTERN, CatalogAdapterError,
                             _get_page, _id_from_path, _links, _read_form, _submit)
from form_parser import parse_forms

SERVICE_ROOT = f"{EDITOR_ROOT}/services"
BLOG_ROOT = f"{EDITOR_ROOT}/blog"
PAGES_ROOT = f"{EDITOR_ROOT}/pages"
SERVICE_PATTERN = re.compile(rf"^{SERVICE_ROOT}/({UUID4_PATTERN})$")
BLOG_PATTERN = re.compile(rf"^{BLOG_ROOT}/({UUID4_PATTERN})$")
SERVICE_COPY_FIELDS = ("title", "summary", "description", "callToAction")
ARTICLE_COPY_FIELDS = ("title", "summary", "body")
PAGE_COPY_FIELDS = {
    "about": ("title", "curators", "selection"),
    "contacts": ("title", "intro", "address", "hours"),
}
CONTACT_FIELDS = ("email", "phone", "telegram", "whatsapp")
STATUSES = {"PUBLISHED", "DRAFT", "WITHDRAWN"}


class ContentAdapterError(Exception):
    """A Stage 3 workflow failure safe to display to an operator."""


class _SnapshotParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.values: dict[str, str] = {}
        self._textarea: str | None = None
        self._textarea_data: list[str] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        values = {name.lower(): value or "" for name, value in attrs}
        if tag.lower() == "input" and values.get("name"):
            self.values.setdefault(values["name"], values.get("value", ""))
        elif tag.lower() == "textarea" and values.get("name"):
            self._textarea = values["name"]
            self._textarea_data = []

    def handle_endtag(self, tag: str) -> None:
        if tag.lower() == "textarea" and self._textarea:
            self.values[self._textarea] = "".join(self._textarea_data)
            self._textarea = None
            self._textarea_data = []

    def handle_data(self, data: str) -> None:
        if self._textarea:
            self._textarea_data.append(data)


def _snapshot(markup: str) -> dict[str, str]:
    parser = _SnapshotParser()
    parser.feed(markup)
    parser.close()
    return parser.values


def load_content_fixtures() -> dict:
    path = Path(__file__).with_name("fixtures") / "content.json"
    try:
        fixture = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError):
        raise ContentAdapterError("Content fixture data is missing or invalid.") from None
    _validate_fixtures(fixture)
    return fixture


def _validate_fixtures(fixture: dict) -> None:
    if not isinstance(fixture, dict):
        raise ContentAdapterError("Content fixture data is incomplete.")
    services = fixture.get("services")
    articles = fixture.get("articles")
    pages = fixture.get("pages")
    contacts = fixture.get("contacts")
    if not isinstance(services, list) or not isinstance(articles, list) \
            or not isinstance(pages, dict) or set(pages) != {"about", "contacts"} \
            or not isinstance(contacts, dict):
        raise ContentAdapterError("Content fixture data is incomplete.")
    if len(services) != 5 or sum(item.get("status") == "PUBLISHED" for item in services) != 4 \
            or sum(item.get("status") == "DRAFT" for item in services) != 1:
        raise ContentAdapterError("Content fixtures must contain four published and one draft service.")
    if len(articles) != 7 or sum(item.get("status") == "PUBLISHED" for item in articles) != 5 \
            or sum(item.get("status") == "DRAFT" for item in articles) != 1 \
            or sum(item.get("status") == "WITHDRAWN" for item in articles) != 1:
        raise ContentAdapterError("Content fixtures must contain five published, one draft, and one withdrawn article.")
    if len({item.get("fixtureId") for item in articles}) != len(articles):
        raise ContentAdapterError("Blog fixture identities must be unique.")
    if len({item.get("serviceKey") for item in services}) != len(services) \
            or any(not item.get("serviceKey", "").startswith("dev-") for item in services):
        raise ContentAdapterError("Service fixtures require unique dev- service keys.")
    dates: dict[str, int] = {}
    for article in articles:
        dates[article.get("articleDate", "")] = dates.get(article.get("articleDate", ""), 0) + 1
    if max(dates.values(), default=0) != 2 or sum(count == 2 for count in dates.values()) != 1:
        raise ContentAdapterError("Exactly two blog fixtures must share a publication date.")

    for item in services:
        _validate_localized_copy(item, SERVICE_COPY_FIELDS, "service", item.get("status"))
    for item in articles:
        _validate_localized_copy(item, ARTICLE_COPY_FIELDS, "article", item.get("status"))
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", item.get("articleDate", "")):
            raise ContentAdapterError("A blog fixture has an invalid shared publication date.")
    for key, fields in PAGE_COPY_FIELDS.items():
        _validate_localized_copy({"copy": pages[key].get("copy"), "status": "PUBLISHED"}, fields, key,
                                 "PUBLISHED")
    if not all(isinstance(contacts.get(field), str) and contacts[field].strip() for field in CONTACT_FIELDS):
        raise ContentAdapterError("Shared contact fixtures are incomplete.")
    if not contacts["email"].endswith(".example") or not contacts["phone"].startswith("+374") \
            or not contacts["whatsapp"].startswith("+") or not contacts["telegram"].startswith("@"):
        raise ContentAdapterError("Shared contact fixtures must use fictional, valid-looking channels.")


def _validate_localized_copy(item: dict, fields: tuple[str, ...], description: str, status: str) -> None:
    if status not in STATUSES or not isinstance(item.get("copy"), dict) \
            or set(item["copy"]) != set(LANGUAGES):
        raise ContentAdapterError(f"A {description} fixture has incomplete language or publication data.")
    for language in LANGUAGES:
        values = item["copy"][language]
        if not isinstance(values, dict) or any(not isinstance(values.get(field), str)
                                               or not values[field].strip() for field in fields):
            raise ContentAdapterError(f"A {description} fixture has incomplete {language} content.")


def _read_translation(client, path: str) -> dict:
    response, _, view = _read_form(client, path, path)
    return {"path": path, "fields": _snapshot(response.text()), "status": view.status or "NEW"}


def _read_service_detail(client, service_id: str, service_key: str) -> dict:
    path = f"{SERVICE_ROOT}/{service_id}"
    response, _, _ = _read_form(client, path, path)
    translations = {
        language: _read_translation(client, f"{path}/translations/{language}")
        for language in LANGUAGES
    }
    return {"id": service_id, "path": path, "serviceKey": service_key,
            "shared": _snapshot(response.text()), "translations": translations}


def _read_services(client) -> list[dict]:
    listing = _get_page(client, SERVICE_ROOT)
    result = []
    for path, service_key in _links(client, listing.text(), SERVICE_PATTERN):
        service_id = _id_from_path(path, SERVICE_PATTERN)
        result.append(_read_service_detail(client, service_id, service_key))
    return result


def _read_article_detail(client, article_id: str) -> dict:
    path = f"{BLOG_ROOT}/{article_id}"
    response, _, _ = _read_form(client, path, path)
    shared = _snapshot(response.text())
    translations = {
        language: _read_translation(client, f"{path}/translations/{language}")
        for language in LANGUAGES
    }
    return {"id": article_id, "path": path, "shared": shared,
            "articleDate": shared.get("articleDate", ""), "translations": translations}


def _read_articles(client) -> list[dict]:
    listing = _get_page(client, BLOG_ROOT)
    result = []
    for path, _ in _links(client, listing.text(), BLOG_PATTERN):
        article_id = _id_from_path(path, BLOG_PATTERN)
        result.append(_read_article_detail(client, article_id))
    return result


def _read_pages(client) -> dict:
    return {
        key: {
            language: _read_translation(client, f"{PAGES_ROOT}/{key}/translations/{language}")
            for language in LANGUAGES
        }
        for key in ("about", "contacts")
    }


def _read_contacts(client) -> dict:
    path = f"{PAGES_ROOT}/contacts"
    response, _, _ = _read_form(client, path, path)
    return _snapshot(response.text())


def read_content(client) -> dict:
    """Read Stage 3 state only through the staff editor forms."""
    return {"services": _read_services(client), "articles": _read_articles(client),
            "pages": _read_pages(client), "contacts": _read_contacts(client)}


def _translation_matches(translation: dict, desired: dict, fields: tuple[str, ...]) -> bool:
    return all(translation["fields"].get(field, "") == desired[field] for field in fields)


def _service_index(inventory: dict) -> dict[str, dict]:
    return {service["serviceKey"]: service for service in inventory["services"]}


def _article_candidates(fixture_article: dict, inventory: dict) -> list[dict]:
    matches = []
    for article in inventory["articles"]:
        titles = {language: article["translations"][language]["fields"].get("title", "")
                  for language in LANGUAGES}
        if any(titles[language] == fixture_article["copy"][language]["title"] for language in LANGUAGES):
            matches.append(article)
    return matches


def _status_conflicts_with_draft(translations: dict, desired_status: str) -> bool:
    return desired_status == "DRAFT" and any(
        translation["status"] not in {"NEW", "DRAFT"} for translation in translations.values())


def _content_collisions(fixture: dict, inventory: dict) -> list[dict]:
    collisions = []
    services = _service_index(inventory)
    for desired in fixture["services"]:
        current = services.get(desired["serviceKey"])
        if current and _status_conflicts_with_draft(current["translations"], desired["status"]):
            collisions.append({"blocking": True,
                               "description": f"service {desired['serviceKey']} cannot be returned to draft"})

    for desired in fixture["articles"]:
        matches = _article_candidates(desired, inventory)
        if len(matches) > 1:
            collisions.append({"blocking": True,
                               "description": f"duplicate article identity {desired['fixtureId']}"})
        if matches and _status_conflicts_with_draft(matches[0]["translations"], desired["status"]):
            collisions.append({"blocking": True,
                               "description": f"article {desired['fixtureId']} cannot be returned to draft"})
    return collisions


def _service_matches(current: dict, desired: dict) -> bool:
    if current["shared"].get("order", "") != str(desired["order"]):
        return False
    return all(current["translations"][language]["status"] == desired["status"]
               and _translation_matches(current["translations"][language], desired["copy"][language],
                                        SERVICE_COPY_FIELDS) for language in LANGUAGES)


def _article_matches(current: dict, desired: dict) -> bool:
    return current["articleDate"] == desired["articleDate"] and all(
        current["translations"][language]["status"] == desired["status"]
        and _translation_matches(current["translations"][language], desired["copy"][language],
                                 ARTICLE_COPY_FIELDS) for language in LANGUAGES)


def _page_matches(inventory: dict, key: str, desired: dict) -> bool:
    return all(inventory["pages"][key][language]["status"] == "PUBLISHED"
               and _translation_matches(inventory["pages"][key][language], desired["copy"][language],
                                        PAGE_COPY_FIELDS[key]) for language in LANGUAGES)


def content_plan_lines(fixture: dict, inventory: dict) -> tuple[list[str], list[dict]]:
    lines = ["Content plan (read-only):", "  Services:"]
    service_index = _service_index(inventory)
    for desired in fixture["services"]:
        current = service_index.get(desired["serviceKey"])
        if current is None:
            state = "missing"
        elif _status_conflicts_with_draft(current["translations"], desired["status"]):
            state = "state conflict"
        else:
            state = "seeded" if _service_matches(current, desired) else "needs update"
        lines.append(f"    {state}: {desired['serviceKey']} ({desired['status'].lower()})")

    lines.append("  Blog:")
    for desired in fixture["articles"]:
        matches = _article_candidates(desired, inventory)
        if len(matches) > 1:
            state = "duplicate identity collision"
        elif matches and _status_conflicts_with_draft(matches[0]["translations"], desired["status"]):
            state = "state conflict"
        elif not matches:
            state = "missing"
        else:
            state = "seeded" if _article_matches(matches[0], desired) else "needs update"
        lines.append(f"    {state}: {desired['fixtureId']} ({desired['status'].lower()}, {desired['articleDate']})")

    lines.append("  Fixed pages:")
    for key in ("about", "contacts"):
        if _page_matches(inventory, key, fixture["pages"][key]) \
                and (key != "contacts" or all(inventory["contacts"].get(field, "") == fixture["contacts"][field]
                                              for field in CONTACT_FIELDS)):
            state = "seeded"
        else:
            state = "needs update"
        lines.append(f"    {state}: {key} (HY/EN/RU)")

    collisions = _content_collisions(fixture, inventory)
    lines.append("  Identity conflicts:")
    if collisions:
        lines.extend(f"    {collision['description']}" for collision in collisions)
    else:
        lines.append("    none")
    return lines, collisions


def print_content_plan(fixture: dict, inventory: dict) -> list[dict]:
    lines, collisions = content_plan_lines(fixture, inventory)
    for line in lines:
        print(line)
    return collisions


def _run_submit(client, page_path: str, fields: list[tuple[str, str]], action_path: str | None = None,
                operation: str = "save", create_pattern: re.Pattern | None = None):
    try:
        return _submit(client, page_path, fields, action_path=action_path, operation=operation,
                       create_pattern=create_pattern)
    except CatalogAdapterError as error:
        raise ContentAdapterError(str(error)) from None


def _save_service_shared(client, current: dict, desired: dict) -> None:
    path = current["path"]
    if current["shared"].get("order", "") == str(desired["order"]):
        return
    _run_submit(client, path, [("order", str(desired["order"]))], action_path=path)


def _save_article_shared(client, current: dict, desired: dict) -> None:
    path = current["path"]
    if current["articleDate"] == desired["articleDate"]:
        return
    _run_submit(client, path, [("articleDate", desired["articleDate"])], action_path=path)


def _save_translation(client, current: dict, desired: dict, fields: tuple[str, ...]) -> dict:
    if _translation_matches(current, desired, fields):
        return current
    values = [(field, desired[field]) for field in fields]
    _run_submit(client, current["path"], values, action_path=current["path"])
    return _read_translation(client, current["path"])


def _transition(client, current: dict, desired_status: str) -> dict:
    path = current["path"]
    status = current["status"]
    if status == desired_status:
        return current
    if desired_status == "DRAFT":
        raise ContentAdapterError("Refusing to demote a published or withdrawn translation to draft.")
    actions = []
    if desired_status == "PUBLISHED":
        if status not in {"DRAFT", "WITHDRAWN"}:
            raise ContentAdapterError("A translation was not ready for publication.")
        actions = ["publish"]
    elif desired_status == "WITHDRAWN":
        if status == "DRAFT":
            actions = ["publish", "withdraw"]
        elif status == "PUBLISHED":
            actions = ["withdraw"]
        else:
            raise ContentAdapterError("A translation was not ready for withdrawal.")
    for action in actions:
        operation = "publish" if action == "publish" else "transition"
        _run_submit(client, path, [], action_path=f"{path}/{action}", operation=operation)
        current = _read_translation(client, path)
        expected = "PUBLISHED" if action == "publish" else "WITHDRAWN"
        if current["status"] != expected:
            raise ContentAdapterError(f"The content {action} transition was not accepted.")
    return current


def _create_service(client, desired: dict) -> dict:
    path = f"{SERVICE_ROOT}/new"
    response = _run_submit(client, path,
                           [("serviceKey", desired["serviceKey"]), ("order", str(desired["order"]))],
                           action_path=SERVICE_ROOT, create_pattern=SERVICE_PATTERN)
    service_id = _id_from_path(client.path(response.url), SERVICE_PATTERN)
    return _read_service_detail(client, service_id, desired["serviceKey"])


def _create_article(client, desired: dict) -> dict:
    path = f"{BLOG_ROOT}/new"
    response = _run_submit(client, path, [("articleDate", desired["articleDate"])],
                           action_path=BLOG_ROOT, create_pattern=BLOG_PATTERN)
    article_id = _id_from_path(client.path(response.url), BLOG_PATTERN)
    return _read_article_detail(client, article_id)


def _apply_services(client, fixture: dict, inventory: dict) -> int:
    existing = _service_index(inventory)
    created = 0
    for desired in fixture["services"]:
        current = existing.get(desired["serviceKey"])
        if current is None:
            current = _create_service(client, desired)
            created += 1
        else:
            current = _read_service_detail(client, current["id"], desired["serviceKey"])
        _save_service_shared(client, current, desired)
        for language in LANGUAGES:
            translation = _read_translation(client, f"{current['path']}/translations/{language}")
            translation = _save_translation(client, translation, desired["copy"][language], SERVICE_COPY_FIELDS)
            _transition(client, translation, desired["status"])
    return created


def _apply_articles(client, fixture: dict, inventory: dict) -> int:
    created = 0
    for desired in fixture["articles"]:
        matches = _article_candidates(desired, inventory)
        current = matches[0] if matches else None
        if current is None:
            current = _create_article(client, desired)
            created += 1
        else:
            current = _read_article_detail(client, current["id"])
        _save_article_shared(client, current, desired)
        for language in LANGUAGES:
            translation = _read_translation(client, f"{current['path']}/translations/{language}")
            translation = _save_translation(client, translation, desired["copy"][language], ARTICLE_COPY_FIELDS)
            _transition(client, translation, desired["status"])
    return created


def _save_contacts(client, fixture: dict, inventory: dict) -> None:
    current = inventory["contacts"]
    desired = fixture["contacts"]
    if all(current.get(field, "") == desired[field] for field in CONTACT_FIELDS):
        return
    path = f"{PAGES_ROOT}/contacts"
    _run_submit(client, path, [(field, desired[field]) for field in CONTACT_FIELDS], action_path=path)


def _apply_pages(client, fixture: dict) -> None:
    _save_contacts(client, fixture, read_content(client))
    for key in ("about", "contacts"):
        for language in LANGUAGES:
            path = f"{PAGES_ROOT}/{key}/translations/{language}"
            _save_translation(client, _read_translation(client, path), fixture["pages"][key]["copy"][language],
                              PAGE_COPY_FIELDS[key])
    for key in ("about", "contacts"):
        for language in LANGUAGES:
            path = f"{PAGES_ROOT}/{key}/translations/{language}"
            _transition(client, _read_translation(client, path), "PUBLISHED")


def apply_content(client, fixture: dict, inventory: dict) -> dict:
    """Apply content only after the caller has preflighted Stage 3 identity conflicts."""
    collisions = _content_collisions(fixture, inventory)
    if any(collision.get("blocking") for collision in collisions):
        raise ContentAdapterError("Content identity collisions were found; no Stage 3 content writes were sent.")
    service_count = _apply_services(client, fixture, inventory)
    fresh_inventory = read_content(client)
    collisions = _content_collisions(fixture, fresh_inventory)
    if any(collision.get("blocking") for collision in collisions):
        raise ContentAdapterError("Content identity collisions were found; no later Stage 3 content writes were sent.")
    article_count = _apply_articles(client, fixture, fresh_inventory)
    _apply_pages(client, fixture)
    return {"services_created": service_count, "articles_created": article_count}


def _delete_item(client, root: str, item: dict, identity: str, pattern: re.Pattern) -> bool:
    delete_path = f"{item['path']}/delete"
    response = _get_page(client, delete_path)
    matching_form = None
    for form in parse_forms(response.text()):
        if form.method == "post" and client.path(form.action or response.url) == client.path(delete_path):
            matching_form = form
            break
    if matching_form is None:
        return False
    if matching_form.csrf_token() is None:
        raise ContentAdapterError("An item confirmation form lacked a CSRF token; no delete was sent.")
    _run_submit(client, delete_path, [], action_path=delete_path)
    listing = _get_page(client, root)
    remaining = _links(client, listing.text(), pattern)
    if any(_id_from_path(path, pattern) == item["id"] for path, _ in remaining):
        raise ContentAdapterError(f"The {identity} remained after its confirmation submission.")
    return True


def remove_content(client, fixture: dict, inventory: dict) -> dict:
    """Remove only fixture-matching articles and services; fixed pages remain in place."""
    removed_articles = []
    retained_articles = []
    for desired in reversed(fixture["articles"]):
        matches = _article_candidates(desired, inventory)
        if len(matches) != 1:
            continue
        current = _read_article_detail(client, matches[0]["id"])
        if not _article_matches(current, desired):
            retained_articles.append(f"{desired['fixtureId']}: content differs from the fixture")
            continue
        if _delete_item(client, BLOG_ROOT, current, "blog article", BLOG_PATTERN):
            removed_articles.append(desired["fixtureId"])
        else:
            retained_articles.append(f"{desired['fixtureId']}: application references block deletion")

    retained_services = []
    removed_services = []
    service_index = _service_index(inventory)
    for desired in reversed(fixture["services"]):
        current = service_index.get(desired["serviceKey"])
        if current is None:
            continue
        current = _read_service_detail(client, current["id"], desired["serviceKey"])
        if not _service_matches(current, desired):
            retained_services.append(f"{desired['serviceKey']}: content differs from the fixture")
            continue
        if _delete_item(client, SERVICE_ROOT, current, "service", SERVICE_PATTERN):
            removed_services.append(desired["serviceKey"])
        else:
            retained_services.append(f"{desired['serviceKey']}: application references block deletion")

    retained_pages = ["about", "contacts"]

    return {"removed_articles": removed_articles, "removed_services": removed_services,
            "retained_articles": retained_articles, "retained_services": retained_services,
            "retained_pages": retained_pages}
