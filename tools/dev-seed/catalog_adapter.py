"""Catalog fixture planning and browser-like editor form workflows."""

import json
import re
from html.parser import HTMLParser
from pathlib import Path

from form_parser import parse_forms
from http_client import HttpClientError

LANGUAGES = ("HY", "EN", "RU")
EDITOR_ROOT = "/staff/editor"
UUID4_PATTERN = r"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}"
ID_PATTERNS = {
    "tag": re.compile(rf"^{EDITOR_ROOT}/tags/({UUID4_PATTERN})$"),
    "region": re.compile(rf"^{EDITOR_ROOT}/destinations/({UUID4_PATTERN})$"),
    "country": re.compile(rf"^{EDITOR_ROOT}/destinations/({UUID4_PATTERN})/countries/({UUID4_PATTERN})$"),
    "subregion": re.compile(
        rf"^{EDITOR_ROOT}/destinations/({UUID4_PATTERN})/countries/({UUID4_PATTERN})/subregions/({UUID4_PATTERN})$"),
    "tour": re.compile(rf"^{EDITOR_ROOT}/tours/({UUID4_PATTERN})$"),
}


class CatalogAdapterError(Exception):
    """A catalog workflow failure safe to display to an operator."""


class _PageParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.links: list[tuple[str, str]] = []
        self.checked: dict[str, set[str]] = {}
        self.selected: dict[str, set[str]] = {}
        self.dd_values: list[str] = []
        self.strong_values: list[str] = []
        self.status: str | None = None
        self.has_errors = False
        self._anchor: tuple[str, list[str]] | None = None
        self._select: str | None = None
        self._option: tuple[str, list[str], bool] | None = None
        self._dd: list[str] | None = None
        self._strong: list[str] | None = None
        self._ignored_depth = 0

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        values = {key.lower(): value or "" for key, value in attrs}
        classes = set(values.get("class", "").split())
        if tag.lower() in {"script", "style"}:
            self._ignored_depth += 1
        if tag.lower() == "a":
            self._anchor = (values.get("href", ""), [])
        if tag.lower() == "input" and "checked" in values:
            name = values.get("name", "")
            if name:
                self.checked.setdefault(name, set()).add(values.get("value", "on"))
        if tag.lower() == "select":
            self._select = values.get("name", "")
            if self._select:
                self.selected.setdefault(self._select, set())
        if tag.lower() == "option" and self._select:
            self._option = (values.get("value", ""), [], "selected" in values)
        if tag.lower() == "dd":
            self._dd = []
        if tag.lower() == "strong":
            self._strong = []
        if "editor-status" in classes:
            self.status = values.get("data-status")
        if "hidden" not in values and (
                "field-error" in classes or "domain-error" in classes or values.get("role") == "alert"):
            self.has_errors = True

    def handle_endtag(self, tag: str) -> None:
        lowered = tag.lower()
        if lowered == "a" and self._anchor is not None:
            self.links.append((self._anchor[0], "".join(self._anchor[1]).strip()))
            self._anchor = None
        if lowered == "option" and self._option is not None:
            value, text, selected = self._option
            if selected and self._select:
                self.selected.setdefault(self._select, set()).add(value or "".join(text).strip())
            self._option = None
        if lowered == "select":
            self._select = None
        if lowered == "dd" and self._dd is not None:
            self.dd_values.append("".join(self._dd).strip())
            self._dd = None
        if lowered == "strong" and self._strong is not None:
            self.strong_values.append("".join(self._strong).strip())
            self._strong = None
        if lowered in {"script", "style"} and self._ignored_depth:
            self._ignored_depth -= 1

    def handle_data(self, data: str) -> None:
        if self._ignored_depth:
            return
        if self._anchor is not None:
            self._anchor[1].append(data)
        if self._option is not None:
            self._option[1].append(data)
        if self._dd is not None:
            self._dd.append(data)
        if self._strong is not None:
            self._strong.append(data)


def _view(markup: str) -> _PageParser:
    parser = _PageParser()
    parser.feed(markup)
    parser.close()
    return parser


def load_fixtures() -> dict:
    path = Path(__file__).with_name("fixtures") / "catalog.json"
    try:
        fixture = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError):
        raise CatalogAdapterError("Catalog fixture data is missing or invalid.") from None
    if not isinstance(fixture, dict) or not fixture.get("tags") or not fixture.get("destinations") or not fixture.get(
            "tours"):
        raise CatalogAdapterError("Catalog fixture data is incomplete.")
    return fixture


def _get_page(client, path: str):
    response = client.get(path)
    if response.status != 200 or client.path(response.url) != client.path(path):
        raise CatalogAdapterError(f"Could not read a catalog editor form (HTTP {response.status}).")
    return response


def _page_form(client, response, action_path: str | None = None):
    wanted = client.path(action_path) if action_path else None
    for form in parse_forms(response.text()):
        if form.method != "post":
            continue
        actual = client.path(form.action or response.url)
        if wanted is None or actual == wanted:
            if form.csrf_token() is None:
                raise CatalogAdapterError("A catalog editor form did not contain a CSRF token; no write was sent.")
            return form
    return None


def _read_form(client, path: str, action_path: str | None = None):
    response = _get_page(client, path)
    form = _page_form(client, response, action_path)
    if form is None:
        raise CatalogAdapterError("A required catalog editor form was not present.")
    return response, form, _view(response.text())


def _form_values(form) -> dict[str, str]:
    values = {}
    for item in form.inputs:
        if item.input_type not in {"hidden", "checkbox", "file", "submit"}:
            values[item.name] = item.value
    return values


def _form_value(form, name: str) -> str:
    return next((item.value for item in form.inputs if item.name == name), "")


def _multipart_body(fields: list[tuple[str, str]]) -> tuple[bytes, str]:
    boundary = "----dev-content-seeder-boundary"
    chunks = []
    for name, value in fields:
        chunks.extend((f"--{boundary}\r\n",
                       f'Content-Disposition: form-data; name="{name}"\r\n\r\n',
                       f"{value}\r\n"))
    chunks.append(f"--{boundary}--\r\n")
    return "".join(chunks).encode("utf-8"), f"multipart/form-data; boundary={boundary}"


def _submit(client, page_path: str, fields: list[tuple[str, str]], action_path: str | None = None,
            operation: str = "save", create_pattern: re.Pattern | None = None,
            multipart: bool = False):
    for attempt in range(2):
        page = _get_page(client, page_path)
        form = _page_form(client, page, action_path)
        if form is None:
            raise CatalogAdapterError("The requested catalog editor action is no longer available.")
        explicit_names = {name for name, _ in fields}
        submitted = [(name, value) for name, value in form.hidden_fields() if name not in explicit_names]
        submitted.extend(fields)
        if multipart:
            body, content_type = _multipart_body(submitted)
            response = client.request("POST", form.action or page.url, body, {"Content-Type": content_type})
        else:
            response = client.post_form(form.action or page.url, submitted)
        if response.status == 409:
            if attempt == 0:
                continue
            raise CatalogAdapterError("The editor state remained stale after one reread and retry.")
        if not 200 <= response.status < 300:
            if operation == "publish":
                raise CatalogAdapterError(
                    "Publishing was rejected; review the fixture content and required catalog fields.")
            raise CatalogAdapterError(f"A catalog editor submission failed (HTTP {response.status}).")
        result_path = client.path(response.url)
        result_view = _view(response.text())
        if result_view.has_errors:
            if operation == "publish":
                raise CatalogAdapterError(
                    "Publishing was rejected; review the fixture content and required catalog fields.")
            raise CatalogAdapterError("A catalog editor rejected fixture data; no response details were displayed.")
        if create_pattern and not create_pattern.fullmatch(result_path):
            raise CatalogAdapterError("A catalog record was not created; the editor did not accept the fixture form.")
        return response
    raise CatalogAdapterError("The editor state remained stale after one reread and retry.")


def _path(client, href: str) -> str:
    return client.path(href)


def _links(client, markup: str, pattern: re.Pattern) -> list[tuple[str, str]]:
    result = []
    for href, label in _view(markup).links:
        try:
            path = _path(client, href)
        except HttpClientError:
            continue
        if pattern.fullmatch(path):
            result.append((path, label))
    return result


def _single_link(client, markup: str, pattern: re.Pattern, description: str) -> str:
    matches = _links(client, markup, pattern)
    if not matches:
        raise CatalogAdapterError(f"The {description} editor link was not present.")
    return matches[0][0]


def _id_from_path(path: str, pattern: re.Pattern, group: int = 1) -> str:
    match = pattern.fullmatch(path)
    if not match:
        raise CatalogAdapterError("The editor returned an unexpected catalog location.")
    return match.group(group)


def _read_tags(client) -> list[dict]:
    listing = _get_page(client, f"{EDITOR_ROOT}/tags")
    result = []
    for path, _ in _links(client, listing.text(), ID_PATTERNS["tag"]):
        response, form, _ = _read_form(client, path, path)
        values = _form_values(form)
        result.append({"id": _id_from_path(path, ID_PATTERNS["tag"]), "path": path,
                       "code": _form_value(form, "code"), "category": _form_value(form, "category"),
                       "labels": {language: values.get(language.lower(), "") for language in LANGUAGES}})
    return result


def _read_destination(client, path: str, kind: str, parent: dict | None = None) -> dict:
    response, form, _ = _read_form(client, path, path)
    values = _form_values(form)
    item = {"kind": kind, "path": path, "parent": parent,
            "names": {language: values.get(language.lower(), "") for language in LANGUAGES},
            "displayOrder": values.get("displayOrder", "")}
    pattern = ID_PATTERNS[kind]
    id_group = {"region": 1, "country": 2, "subregion": 3}[kind]
    item["id"] = _id_from_path(path, pattern, id_group)
    if kind == "country":
        match = pattern.fullmatch(path)
        item["region_id"] = match.group(1)
    elif kind == "subregion":
        match = pattern.fullmatch(path)
        item["region_id"] = match.group(1)
        item["country_id"] = match.group(2)
    return item


def _read_destinations(client) -> list[dict]:
    listing = _get_page(client, f"{EDITOR_ROOT}/destinations")
    regions = _links(client, listing.text(), ID_PATTERNS["region"])
    result = []
    for region_path, _ in regions:
        region = _read_destination(client, region_path, "region")
        result.append(region)
        region_page = _get_page(client, region_path)
        country_pattern = re.compile(re.escape(region_path) + rf"/countries/({UUID4_PATTERN})$")
        countries = _links(client, region_page.text(), country_pattern)
        for country_path, _ in countries:
            country = _read_destination(client, country_path, "country", region)
            country["region_id"] = region["id"]
            result.append(country)
            country_page = _get_page(client, country_path)
            subregion_pattern = re.compile(re.escape(country_path) + rf"/subregions/({UUID4_PATTERN})$")
            for subregion_path, _ in _links(client, country_page.text(), subregion_pattern):
                subregion = _read_destination(client, subregion_path, "subregion", country)
                subregion["region_id"] = region["id"]
                subregion["country_id"] = country["id"]
                result.append(subregion)
    return result


def _read_translation(client, tour_id: str, language: str) -> dict:
    path = f"{EDITOR_ROOT}/tours/{tour_id}/translations/{language}"
    response, form, view = _read_form(client, path, path)
    values = _form_values(form)
    status = view.status or "NEW"
    return {"path": path, "title": values.get("title", ""), "status": status}


def _read_rates(client, tour_id: str) -> list[dict]:
    path = f"{EDITOR_ROOT}/tours/{tour_id}/rates"
    response = _get_page(client, path)
    values = _view(response.text()).dd_values
    rates = []
    for index in range(0, len(values) - 2, 3):
        start, end, amount = values[index:index + 3]
        if re.fullmatch(r"\d{4}-\d{2}-\d{2}", start) and re.fullmatch(r"\d{4}-\d{2}-\d{2}", end):
            try:
                rates.append({"startDate": start, "endDate": end, "amountAmd": int(amount.replace(",", ""))})
            except ValueError:
                continue
    return rates


def _read_options(client, tour_id: str) -> list[dict]:
    path = f"{EDITOR_ROOT}/tours/{tour_id}/options"
    listing = _get_page(client, path)
    pattern = re.compile(re.escape(path) + rf"/({UUID4_PATTERN})$")
    result = []
    for option_path, _ in _links(client, listing.text(), pattern):
        response, form, view = _read_form(client, option_path, option_path)
        values = _form_values(form)
        key = view.strong_values[0] if view.strong_values else ""
        result.append({"id": _id_from_path(option_path, pattern), "path": option_path, "optionKey": key,
                       "kind": next(iter(view.selected.get("kind", set())), ""),
                       "activityKey": values.get("activityKey", ""),
                       "labels": {language: values.get(language.lower(), "") for language in LANGUAGES},
                       "deltaAmd": values.get("deltaAmd", "")})
    return result


def _read_tours(client) -> list[dict]:
    listing = _get_page(client, f"{EDITOR_ROOT}/tours")
    result = []
    for path, _ in _links(client, listing.text(), ID_PATTERNS["tour"]):
        response, form, view = _read_form(client, path, path)
        values = _form_values(form)
        tour_id = _id_from_path(path, ID_PATTERNS["tour"])
        translations = {language: _read_translation(client, tour_id, language) for language in LANGUAGES}
        assignment_path = f"{EDITOR_ROOT}/tours/{tour_id}/countries"
        assignment_page = _get_page(client, assignment_path)
        assignment_view = _view(assignment_page.text())
        result.append({"id": tour_id, "path": path, "translations": translations,
                       "months": view.checked.get("suitableMonths", set()),
                       "tagIds": view.checked.get("tagIds", set()),
                       "featured": bool(view.checked.get("featured")),
                       "countryIds": assignment_view.checked.get("countryIds", set()),
                       "subregionIds": assignment_view.checked.get("subregionIds", set()),
                       "rates": _read_rates(client, tour_id), "options": _read_options(client, tour_id)})
    return result


def read_catalog(client) -> dict:
    """Read visible catalog state exclusively through staff editor pages."""
    return {"tags": _read_tags(client), "destinations": _read_destinations(client), "tours": _read_tours(client)}


def _destination_items(fixture: dict):
    for region in fixture["destinations"]:
        yield "region", region, None
        for country in region.get("countries", []):
            yield "country", country, region
            for subregion in country.get("subregions", []):
                yield "subregion", subregion, country


def _tag_map(inventory: dict) -> dict[str, dict]:
    return {item["code"]: item for item in inventory["tags"]}


def _destination_map(fixture: dict, inventory: dict) -> dict[str, dict]:
    result = {}
    for kind, item, parent in _destination_items(fixture):
        candidates = [destination for destination in inventory["destinations"]
                      if destination["kind"] == kind and destination["names"]["HY"] == item["names"]["HY"]]
        if parent:
            parent_record = result.get(parent["key"])
            if parent_record is None:
                continue
            if kind == "country":
                candidates = [candidate for candidate in candidates
                              if candidate.get("region_id") == parent_record["id"]]
            elif kind == "subregion":
                candidates = [candidate for candidate in candidates
                              if candidate.get("country_id") == parent_record["id"]]
        if len(candidates) == 1:
            result[item["key"]] = candidates[0]
    return result


def _tour_map(fixture: dict, inventory: dict) -> dict[str, dict]:
    result = {}
    for fixture_tour in fixture["tours"]:
        match = next((tour for tour in inventory["tours"]
                      if any(tour["translations"][language]["title"] == fixture_tour["titles"][language]
                             for language in LANGUAGES)), None)
        if match:
            result[fixture_tour["key"]] = match
    return result


def _option_values(item: dict) -> tuple:
    return (item.get("kind", ""), item.get("activityKey", ""), item.get("labels", {}), str(item.get("deltaAmd", "")))


def _fixture_option_values(item: dict) -> tuple:
    return (item["kind"], item.get("activityKey", ""), item["labels"], str(item["deltaAmd"]))


def _rate_key(rate: dict) -> tuple:
    return (rate["startDate"], rate["endDate"], int(rate["amountAmd"]))


def _tour_translation_lines(fixture_tour: dict, existing: dict | None) -> list[str]:
    lines = []
    for language in LANGUAGES:
        expected_status = fixture_tour["statuses"][language]
        current = existing["translations"][language] if existing else None
        if current is None or not current["title"]:
            state = "missing"
        elif current["title"] == fixture_tour["titles"][language]:
            state = f"seeded/{current['status']}"
        else:
            state = "collision"
        lines.append(f"{language}={state} (target {expected_status})")
    return lines


def _collisions(fixture: dict, inventory: dict) -> list[dict]:
    expected_tags = {item["code"]: item for item in fixture["tags"]}
    collisions = []
    for tag in inventory["tags"]:
        expected = expected_tags.get(tag["code"])
        if expected and tag["category"] != expected["category"]:
            collisions.append({"blocking": True, "description": f"tag code {tag['code']}"})

    destination_matches = _destination_map(fixture, inventory)
    for kind, item, parent in _destination_items(fixture):
        same_name = [destination for destination in inventory["destinations"]
                     if destination["kind"] == kind
                     and destination["names"]["HY"] == item["names"]["HY"]]
        if parent:
            parent_record = destination_matches.get(parent["key"])
            parent_id_field = "region_id" if kind == "country" else "country_id"
            same_name = [destination for destination in same_name
                         if parent_record and destination.get(parent_id_field) == parent_record["id"]]
        current = destination_matches.get(item["key"])
        if same_name and (current is None or len(same_name) > 1):
            collisions.append({"blocking": True, "description": f"destination identity {item['key']} ({kind})"})

    for item in fixture["tours"]:
        matches = [tour for tour in inventory["tours"]
                   if any(tour["translations"][language]["title"] == item["titles"][language]
                          for language in LANGUAGES)]
        if len(matches) > 1:
            collisions.append({"blocking": True, "description": f"duplicate tour identity {item['key']}"})
    return collisions


def plan_lines(fixture: dict, inventory: dict) -> tuple[list[str], list[dict]]:
    tags = _tag_map(inventory)
    destinations = _destination_map(fixture, inventory)
    tours = _tour_map(fixture, inventory)
    lines = ["Catalog plan (read-only):", "  Tags:"]
    for item in fixture["tags"]:
        current = tags.get(item["code"])
        state = "missing" if current is None else (
            "seeded" if current["category"] == item["category"] else "collision")
        lines.append(f"    {state}: {item['code']} ({item['category']})")
    lines.append("  Destinations:")
    for kind, item, _ in _destination_items(fixture):
        current = destinations.get(item["key"])
        state = "missing" if current is None else "seeded"
        lines.append(f"    {state}: {kind} {item['key']}")
    lines.append("  Tours:")
    destination_ids = {key: item["id"] for key, item in destinations.items()}
    for item in fixture["tours"]:
        current = tours.get(item["key"])
        state = "missing" if current is None else "seeded"
        details = ", ".join(_tour_translation_lines(item, current))
        rates = current["rates"] if current else []
        options = current["options"] if current else []
        expected_rates = {_rate_key(rate) for rate in item.get("rates", [])}
        actual_rates = {_rate_key(rate) for rate in rates}
        rate_state = f"rates {len(expected_rates & actual_rates)}/{len(expected_rates)} seeded"
        actual_options = {option["optionKey"]: option for option in options}
        matching_options = sum(1 for option in item.get("options", [])
                               if option["optionKey"] in actual_options
                               and _option_values(actual_options[option["optionKey"]]) == _fixture_option_values(
            option))
        option_state = f"options {matching_options}/{len(item.get('options', []))} seeded"
        expected_countries = {str(destination_ids[key]) for key in item["countries"]
                              if key in destination_ids}
        expected_subregions = {str(destination_ids[key]) for key in item["subregions"]
                               if key in destination_ids}
        assignment_state = "missing"
        if current and len(expected_countries) == len(item["countries"]) \
                and len(expected_subregions) == len(item["subregions"]):
            assignment_state = ("seeded" if current["countryIds"] == expected_countries
                                            and current["subregionIds"] == expected_subregions else "missing")
        lines.append(f"    {state}: {item['key']} ({details}; assignment {assignment_state}; "
                     f"{rate_state}; {option_state})")
    collisions = _collisions(fixture, inventory)
    if collisions:
        lines.append("  Identity conflicts:")
        for collision in collisions:
            lines.append(f"    {collision['description']}")
    else:
        lines.append("  Identity conflicts: none")
    return lines, collisions


def print_plan(fixture: dict, inventory: dict) -> list[dict]:
    lines, collisions = plan_lines(fixture, inventory)
    for line in lines:
        print(line)
    return collisions


def _names_fields(item: dict, display_order: int) -> list[tuple[str, str]]:
    return [(language.lower(), item["names"][language]) for language in LANGUAGES] + [
        ("displayOrder", str(display_order))]


def _create_pattern(kind: str, parent_path: str | None = None) -> re.Pattern:
    if kind == "tag":
        return ID_PATTERNS["tag"]
    if kind == "region":
        return ID_PATTERNS["region"]
    if kind == "country":
        return re.compile(re.escape(parent_path or "") + rf"/countries/({UUID4_PATTERN})$")
    if kind == "subregion":
        return re.compile(re.escape(parent_path or "") + rf"/subregions/({UUID4_PATTERN})$")
    return ID_PATTERNS["tour"]


def _apply_tags(client, fixture: dict, inventory: dict) -> dict[str, str]:
    result = {}
    actual = _tag_map(inventory)
    listing = _get_page(client, f"{EDITOR_ROOT}/tags")
    new_path = _single_link(client, listing.text(), re.compile(r"^/staff/editor/tags/new$"), "new tag")
    for item in fixture["tags"]:
        current = actual.get(item["code"])
        if current:
            if current["category"] != item["category"]:
                raise CatalogAdapterError(f"Refusing to modify catalog tag {item['code']} with a different category.")
            result[item["code"]] = current["id"]
            continue
        fields = [("code", item["code"]), ("category", item["category"])]
        fields.extend((language.lower(), item["labels"][language]) for language in LANGUAGES)
        response = _submit(client, new_path, fields, create_pattern=ID_PATTERNS["tag"])
        tag_id = _id_from_path(client.path(response.url), ID_PATTERNS["tag"])
        result[item["code"]] = tag_id
    return result


def _apply_destinations(client, fixture: dict, inventory: dict) -> dict[str, dict]:
    result = _destination_map(fixture, inventory)
    listing = _get_page(client, f"{EDITOR_ROOT}/destinations")
    region_new = _single_link(client, listing.text(), re.compile(r"^/staff/editor/destinations/new$"), "new region")
    for region in fixture["destinations"]:
        existing = result.get(region["key"])
        if existing is None:
            response = _submit(client, region_new, _names_fields(region, region["displayOrder"]),
                               create_pattern=ID_PATTERNS["region"], multipart=True)
            path = client.path(response.url)
            existing = {"id": _id_from_path(path, ID_PATTERNS["region"]), "path": path,
                        "names": region["names"], "kind": "region"}
            result[region["key"]] = existing
        region_path = existing["path"]
        region_page = _get_page(client, region_path)
        for country in region.get("countries", []):
            existing_country = result.get(country["key"])
            if existing_country is None:
                country_new = _single_link(client, region_page.text(),
                                           re.compile(re.escape(region_path) + r"/countries/new$"), "new country")
                expected = _create_pattern("country", region_path)
                response = _submit(client, country_new, _names_fields(country, country["displayOrder"]),
                                   create_pattern=expected, multipart=True)
                path = client.path(response.url)
                existing_country = {"id": _id_from_path(path, expected), "path": path,
                                    "names": country["names"], "kind": "country", "region_id": existing["id"]}
                result[country["key"]] = existing_country
            country_page = _get_page(client, existing_country["path"])
            for subregion in country.get("subregions", []):
                existing_subregion = result.get(subregion["key"])
                if existing_subregion is None:
                    subregion_new = _single_link(
                        client, country_page.text(),
                        re.compile(re.escape(existing_country["path"]) + r"/subregions/new$"), "new subregion")
                    expected = _create_pattern("subregion", existing_country["path"])
                    response = _submit(client, subregion_new, _names_fields(subregion, subregion["displayOrder"]),
                                       create_pattern=expected, multipart=True)
                    path = client.path(response.url)
                    existing_subregion = {"id": _id_from_path(path, expected), "path": path,
                                          "names": subregion["names"], "kind": "subregion",
                                          "country_id": existing_country["id"], "region_id": existing["id"]}
                    result[subregion["key"]] = existing_subregion
    return result


def _tour_tag_codes(tour: dict, tags: dict[str, str]) -> list[str]:
    missing = [code for code in tour["tags"] if code not in tags]
    if missing:
        raise CatalogAdapterError("A required catalog tag is unavailable for a tour fixture.")
    return [tags[code] for code in tour["tags"]]


def _create_tour(client, fixture_tour: dict, tag_ids: dict[str, str]) -> dict:
    listing = _get_page(client, f"{EDITOR_ROOT}/tours")
    new_path = _single_link(client, listing.text(), re.compile(r"^/staff/editor/tours/new$"), "new tour")
    fields = [("pace", fixture_tour["pace"])]
    fields.extend(("suitableMonths", str(month)) for month in fixture_tour["months"])
    fields.extend(("tagIds", str(tag_id)) for tag_id in _tour_tag_codes(fixture_tour, tag_ids))
    if fixture_tour["featured"]:
        fields.append(("featured", "true"))
    response = _submit(client, new_path, fields, create_pattern=ID_PATTERNS["tour"])
    path = client.path(response.url)
    return {"id": _id_from_path(path, ID_PATTERNS["tour"]), "path": path,
            "translations": {}, "rates": [], "options": []}


def _translation_copy(fixture: dict, tour: dict, language: str) -> dict:
    values = dict(fixture["copy"][language])
    values["title"] = tour["titles"][language]
    if "itinerary" in tour and language in tour["itinerary"]:
        values["itinerary"] = tour["itinerary"][language]
    return values


def _translation_state(client, tour_id: str, language: str) -> dict:
    return _read_translation(client, tour_id, language)


def _save_translation(client, fixture: dict, tour: dict, tour_id: str, language: str) -> dict:
    path = f"{EDITOR_ROOT}/tours/{tour_id}/translations/{language}"
    response, form, view = _read_form(client, path, path)
    current_title = _form_values(form).get("title", "")
    desired = _translation_copy(fixture, tour, language)
    if current_title != desired["title"]:
        fields = [(name, desired[name]) for name in
                  ("title", "summary", "whomItSuits", "signatureExperience", "itinerary")]
        _submit(client, path, fields, action_path=path)
    return _translation_state(client, tour_id, language)


def _transition_translation(client, tour_id: str, language: str, action: str) -> dict:
    path = f"{EDITOR_ROOT}/tours/{tour_id}/translations/{language}"
    action_path = f"{path}/{action}"
    response = _get_page(client, path)
    form = _page_form(client, response, action_path)
    if form is None:
        state = _view(response.text()).status or "NEW"
        if action == "publish" and state == "PUBLISHED":
            return _translation_state(client, tour_id, language)
        if action == "withdraw" and state == "WITHDRAWN":
            return _translation_state(client, tour_id, language)
        raise CatalogAdapterError("The requested publication transition form was not present.")
    _submit(client, path, [], action_path=action_path, operation=action)
    result = _translation_state(client, tour_id, language)
    expected = "PUBLISHED" if action == "publish" else "WITHDRAWN"
    if result["status"] != expected:
        raise CatalogAdapterError("The catalog publication transition was not accepted.")
    return result


def _assign_tour(client, tour_id: str, countries: list[str], subregions: list[str]) -> None:
    path = f"{EDITOR_ROOT}/tours/{tour_id}/countries"
    response, form, view = _read_form(client, path, path)
    current_countries = view.checked.get("countryIds", set())
    current_subregions = view.checked.get("subregionIds", set())
    wanted_countries = {str(value) for value in countries}
    wanted_subregions = {str(value) for value in subregions}
    if current_countries == wanted_countries and current_subregions == wanted_subregions:
        return
    fields = [("countryIds", value) for value in sorted(wanted_countries)]
    fields.extend(("subregionIds", value) for value in sorted(wanted_subregions))
    _submit(client, path, fields, action_path=path)


def _apply_rates(client, tour_id: str, rates: list[dict]) -> None:
    path = f"{EDITOR_ROOT}/tours/{tour_id}/rates"
    for rate in rates:
        actual = {_rate_key(item) for item in _read_rates(client, tour_id)}
        if _rate_key(rate) in actual:
            continue
        fields = [("startDate", rate["startDate"]), ("endDate", rate["endDate"]),
                  ("amountAmd", str(rate["amountAmd"]))]
        _submit(client, path, fields, action_path=path)


def _option_form_values(option: dict) -> list[tuple[str, str]]:
    return [("kind", option["kind"]), ("activityKey", option.get("activityKey", ""))] + [
        (language.lower(), option["labels"][language]) for language in LANGUAGES
    ] + [("deltaAmd", str(option["deltaAmd"]))]


def _apply_options(client, tour_id: str, options: list[dict]) -> None:
    listing_path = f"{EDITOR_ROOT}/tours/{tour_id}/options"
    for desired in options:
        existing = next((option for option in _read_options(client, tour_id)
                         if option["optionKey"] == desired["optionKey"]), None)
        if existing:
            if _option_values(existing) != _fixture_option_values(desired):
                _submit(client, existing["path"], _option_form_values(desired), action_path=existing["path"])
            continue
        fields = [("optionKey", desired["optionKey"])] + _option_form_values(desired)
        _submit(client, listing_path, fields, action_path=listing_path)


def apply_catalog(client, fixture: dict, inventory: dict) -> int:
    """Apply only catalog fixtures in dependency order, preserving unrelated records."""
    collisions = _collisions(fixture, inventory)
    blocking = [collision for collision in collisions if collision.get("blocking")]
    if blocking:
        raise CatalogAdapterError("Catalog identity collisions were found; no catalog writes were sent.")
    tag_ids = _apply_tags(client, fixture, inventory)
    destination_ids = _apply_destinations(client, fixture, inventory)
    tours = _tour_map(fixture, inventory)
    for fixture_tour in fixture["tours"]:
        current = tours.get(fixture_tour["key"])
        if current is None:
            current = _create_tour(client, fixture_tour, tag_ids)
            tours[fixture_tour["key"]] = current
        tour_id = current["id"]
        for language in LANGUAGES:
            _save_translation(client, fixture, fixture_tour, tour_id, language)
        country_ids = [destination_ids[key]["id"] for key in fixture_tour["countries"]]
        subregion_ids = [destination_ids[key]["id"] for key in fixture_tour["subregions"]]
        _assign_tour(client, tour_id, country_ids, subregion_ids)
        for language in LANGUAGES:
            desired_status = fixture_tour["statuses"][language]
            status = _translation_state(client, tour_id, language)["status"]
            if desired_status == "PUBLISHED" and status != "PUBLISHED":
                _transition_translation(client, tour_id, language, "publish")
            elif desired_status == "DRAFT" and status == "PUBLISHED":
                raise CatalogAdapterError(
                    f"Refusing to demote published {language} translation on {fixture_tour['key']}.")
        _apply_rates(client, tour_id, fixture_tour.get("rates", []))
        _apply_options(client, tour_id, fixture_tour.get("options", []))
