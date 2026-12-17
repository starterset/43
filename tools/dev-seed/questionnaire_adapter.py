"""Stage 4 questionnaire fixture planning and browser-like editor workflows."""

import json
import re
from decimal import Decimal, InvalidOperation
from html.parser import HTMLParser
from pathlib import Path

from catalog_adapter import (EDITOR_ROOT, CatalogAdapterError, _destination_map,
                             _get_page, _id_from_path, _links, _read_form, _submit, _view)
from form_parser import parse_forms

LANGUAGES = ("HY", "EN", "RU")
ROOT = f"{EDITOR_ROOT}/questionnaire"
QUESTIONS = f"{ROOT}/questions"
QUESTION_PATTERN = re.compile(re.escape(QUESTIONS) + r"/([1-9]\d*)$")
WEIGHT_PATTERN = re.compile(re.escape(ROOT) + r"/weights/([1-9]\d*)$")
AVAILABLE_TEXT = {
    "Հարցաշարի կարգավիճակը՝ հասանելի է ճանապարհորդներին։",
    "Questionnaire status: available to travelers.",
    "Статус анкеты: доступна для путешественников.",
}


class QuestionnaireAdapterError(Exception):
    """A questionnaire workflow failure safe to display to an operator."""


class _FormValueParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.values: dict[str, str] = {}
        self.choices: dict[str, set[str]] = {}
        self._in_form = False
        self._select: str | None = None
        self._selected: str | None = None
        self._option: tuple[str, list[str], bool] | None = None
        self._textarea: str | None = None
        self._textarea_data: list[str] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        values = {name.lower(): value or "" for name, value in attrs}
        lowered = tag.lower()
        if lowered == "form":
            self._in_form = True
        elif not self._in_form:
            return
        elif lowered == "input" and values.get("name"):
            name = values["name"]
            if values.get("type", "text").lower() == "checkbox":
                if "checked" in values:
                    self.values[name] = values.get("value", "on")
            else:
                self.values.setdefault(name, values.get("value", ""))
        elif lowered == "select" and values.get("name"):
            self._select = values["name"]
            self._selected = None
            self.choices.setdefault(self._select, set())
        elif lowered == "option" and self._select:
            self._option = (values.get("value", ""), [], "selected" in values)
        elif lowered == "textarea" and values.get("name"):
            self._textarea = values["name"]
            self._textarea_data = []

    def handle_endtag(self, tag: str) -> None:
        lowered = tag.lower()
        if lowered == "option" and self._option is not None and self._select:
            value, text, selected = self._option
            self.choices[self._select].add(value)
            if selected:
                self._selected = value or "".join(text).strip()
            self._option = None
        elif lowered == "select" and self._select:
            if self._selected is not None:
                self.values[self._select] = self._selected
            self._select = None
            self._selected = None
        elif lowered == "textarea" and self._textarea:
            self.values[self._textarea] = "".join(self._textarea_data)
            self._textarea = None
            self._textarea_data = []
        elif lowered == "form":
            self._in_form = False

    def handle_data(self, data: str) -> None:
        if self._option is not None:
            self._option[1].append(data)
        if self._textarea:
            self._textarea_data.append(data)


class _StatusParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.statuses: list[str] = []
        self._status: list[str] | None = None

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        values = {name.lower(): value or "" for name, value in attrs}
        if tag.lower() == "p" and "font-semibold" in values.get("class", "").split():
            self._status = []

    def handle_endtag(self, tag: str) -> None:
        if tag.lower() == "p" and self._status is not None:
            self.statuses.append("".join(self._status).strip())
            self._status = None

    def handle_data(self, data: str) -> None:
        if self._status is not None:
            self._status.append(data)


def _snapshot(markup: str) -> tuple[dict[str, str], dict[str, set[str]]]:
    parser = _FormValueParser()
    parser.feed(markup)
    parser.close()
    return parser.values, parser.choices


def load_questionnaire_fixtures() -> dict:
    path = Path(__file__).with_name("fixtures") / "questionnaire.json"
    try:
        fixture = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError):
        raise QuestionnaireAdapterError("Questionnaire fixture data is missing or invalid.") from None
    _validate_fixture(fixture)
    return fixture


def _validate_fixture(fixture: dict) -> None:
    if not isinstance(fixture, dict) or not isinstance(fixture.get("questions"), list) \
            or not 6 <= len(fixture["questions"]) <= 8:
        raise QuestionnaireAdapterError("Questionnaire fixtures must contain six to eight questions.")
    if not isinstance(fixture.get("scoringWeights"), dict) or not isinstance(fixture.get("profiles"), dict):
        raise QuestionnaireAdapterError("Questionnaire fixture data is incomplete.")

    question_keys: set[str] = set()
    option_keys: set[str] = set()
    mapping_codes: set[str] = set()
    for question in fixture["questions"]:
        if not isinstance(question, dict):
            raise QuestionnaireAdapterError("A questionnaire question fixture is invalid.")
        key = question.get("key")
        if not isinstance(key, str) or not key or len(key) > 100 or key in question_keys:
            raise QuestionnaireAdapterError("Questionnaire question keys must be unique and valid.")
        question_keys.add(key)
        if question.get("category") not in {"INTEREST", "PACE", "BUDGET_BAND", "GROUP_TYPE", "REGION", "TRAVEL_DATES"} \
                or question.get("answerType") not in {"SINGLE_CHOICE", "MULTIPLE_CHOICE", "DATE_OR_MONTH"} \
                or not isinstance(question.get("order"), int) or question["order"] < 0 \
                or question.get("active") is not True or not isinstance(question.get("required"), bool):
            raise QuestionnaireAdapterError("A questionnaire question has invalid editor fields.")
        prompts = question.get("prompts")
        if not isinstance(prompts, dict) or set(prompts) != set(LANGUAGES) \
                or any(not isinstance(prompts.get(language), str)
                       or not prompts[language].strip() for language in LANGUAGES):
            raise QuestionnaireAdapterError("Every questionnaire prompt must contain HY, EN, and RU text.")
        options = question.get("options")
        if not isinstance(options, list):
            raise QuestionnaireAdapterError("Questionnaire options must be a list.")
        if question["answerType"] == "DATE_OR_MONTH" and options:
            raise QuestionnaireAdapterError("Date questions cannot contain answer options.")
        if question["required"] and question["answerType"] != "DATE_OR_MONTH" and not options:
            raise QuestionnaireAdapterError("Required choice questions need active answer options.")
        region_question = key == "traveler-region"
        if region_question != (question["category"] == "REGION"
                               and question["answerType"] == "SINGLE_CHOICE"):
            raise QuestionnaireAdapterError("Only the reserved traveler-region key may use typed geography.")
        if region_question and question["required"]:
            raise QuestionnaireAdapterError("The typed-geography question must remain optional.")

        for option in options:
            if not isinstance(option, dict):
                raise QuestionnaireAdapterError("A questionnaire option fixture is invalid.")
            option_key = option.get("key")
            if not isinstance(option_key, str) or not option_key or len(option_key) > 100 \
                    or option_key in option_keys:
                raise QuestionnaireAdapterError("Questionnaire option keys must be unique and valid.")
            option_keys.add(option_key)
            labels = option.get("labels")
            if not isinstance(labels, dict) or set(labels) != set(LANGUAGES) \
                    or any(not isinstance(labels.get(language), str)
                           or not labels[language].strip() for language in LANGUAGES):
                raise QuestionnaireAdapterError("Every questionnaire option label must contain HY, EN, and RU text.")
            mappings = option.get("mappings")
            if not isinstance(mappings, list):
                raise QuestionnaireAdapterError("Questionnaire mappings must be a list.")
            if region_question:
                if mappings:
                    raise QuestionnaireAdapterError("Geographic options cannot have scoring mappings.")
                if option_key == "no-preference":
                    if option.get("target") is not None:
                        raise QuestionnaireAdapterError("No preference cannot have a geographic target.")
                elif not isinstance(option.get("target"), dict) \
                        or option["target"].get("kind") not in {"region", "country", "subregion"} \
                        or not isinstance(option["target"].get("key"), str):
                    raise QuestionnaireAdapterError("Every active geography choice needs a typed target.")
            else:
                if option.get("target") is not None:
                    raise QuestionnaireAdapterError("Only geographic options can have a target.")
                for mapping in mappings:
                    if not isinstance(mapping, dict) or not isinstance(mapping.get("tagCode"), str):
                        raise QuestionnaireAdapterError("A questionnaire mapping is invalid.")
                    if mapping["tagCode"] in mapping_codes:
                        # The same scoring key may appear on multiple options, but not twice on one option.
                        if sum(item.get("tagCode") == mapping["tagCode"] for item in mappings) > 1:
                            raise QuestionnaireAdapterError("An option cannot map the same scoring key twice.")
                    mapping_codes.add(mapping["tagCode"])
                    _parse_decimal(mapping.get("weight"), "A mapping weight is invalid.")

    weights = fixture["scoringWeights"]
    if not mapping_codes.issubset(weights):
        raise QuestionnaireAdapterError("Every questionnaire scoring key needs a global scoring weight.")
    for value in weights.values():
        parsed = _parse_decimal(value, "A global scoring weight is invalid.")
        if parsed < 0:
            raise QuestionnaireAdapterError("Scoring weights must be zero or more.")
    for name in ("typical", "noMatch"):
        if not isinstance(fixture["profiles"].get(name), dict):
            raise QuestionnaireAdapterError("Questionnaire profile examples are incomplete.")
    if fixture["questions"][-2].get("key") != "traveler-region" \
            or fixture["questions"][-1].get("answerType") != "DATE_OR_MONTH":
        raise QuestionnaireAdapterError("Questionnaire geography and date fixtures are incomplete.")


def _parse_decimal(value, error_message: str) -> Decimal:
    try:
        return Decimal(str(value))
    except (InvalidOperation, ValueError, TypeError):
        raise QuestionnaireAdapterError(error_message) from None


def _decimal_equal(left, right) -> bool:
    if left is None or str(left).strip() == "":
        return False
    try:
        return Decimal(str(left)) == Decimal(str(right))
    except (InvalidOperation, ValueError, TypeError):
        return False


def _read_editor_form(client, path: str):
    try:
        response, form, _ = _read_form(client, path, path)
    except CatalogAdapterError as error:
        raise QuestionnaireAdapterError(str(error).replace("catalog", "questionnaire")) from None
    values, choices = _snapshot(response.text())
    return response, form, values, choices


def _id_map(catalog_inventory: dict) -> dict[int, str]:
    return {item["id"]: item["code"] for item in catalog_inventory.get("tags", [])}


def _read_question_detail(client, path: str, question_id: int, listing_markup: str,
                          catalog_inventory: dict) -> dict:
    _, _, values, _ = _read_editor_form(client, path)
    question = {
        "id": question_id,
        "path": path,
        "key": values.get("key", ""),
        "category": values.get("category", ""),
        "answerType": values.get("answerType", ""),
        "order": values.get("order", ""),
        "active": values.get("active", "").lower() in {"true", "on"},
        "required": values.get("required", "").lower() in {"true", "on"},
        "prompts": {language: values.get(language.lower(), "") for language in LANGUAGES},
        "options": [],
    }
    tag_codes = _id_map(catalog_inventory)
    option_pattern = re.compile(re.escape(path) + r"/options/([1-9]\d*)$")
    for option_path, _ in _links(client, listing_markup, option_pattern):
        option_id = _id_from_path(option_path, option_pattern)
        _, _, option_values, _ = _read_editor_form(client, option_path)
        option = {
            "id": option_id,
            "path": option_path,
            "key": option_values.get("key", ""),
            "order": option_values.get("order", ""),
            "active": option_values.get("active", "").lower() in {"true", "on"},
            "labels": {language: option_values.get(language.lower(), "") for language in LANGUAGES},
            "target": option_values.get("target", ""),
            "mappings": [],
        }
        mapping_pattern = re.compile(re.escape(option_path) + r"/mappings/([1-9]\d*)$")
        for mapping_path, _ in _links(client, listing_markup, mapping_pattern):
            mapping_id = _id_from_path(mapping_path, mapping_pattern)
            _, _, mapping_values, _ = _read_editor_form(client, mapping_path)
            try:
                tag_id = int(mapping_values.get("tagId", ""))
            except ValueError:
                tag_id = -1
            option["mappings"].append({
                "id": mapping_id,
                "path": mapping_path,
                "tagId": tag_id,
                "tagCode": tag_codes.get(tag_id, ""),
                "weight": mapping_values.get("weight", ""),
            })
        question["options"].append(option)
    return question


def read_questionnaire(client, catalog_inventory: dict) -> dict:
    """Read question, option, mapping, weight, and definition state through editor pages only."""
    try:
        listing = _get_page(client, ROOT)
        questions = []
        for path, _ in _links(client, listing.text(), QUESTION_PATTERN):
            question_id = _id_from_path(path, QUESTION_PATTERN)
            questions.append(_read_question_detail(client, path, question_id, listing.text(), catalog_inventory))

        tag_codes = _id_map(catalog_inventory)
        weights = {}
        for path, _ in _links(client, listing.text(), WEIGHT_PATTERN):
            tag_id = _id_from_path(path, WEIGHT_PATTERN)
            code = tag_codes.get(tag_id)
            if not code:
                continue
            _, _, values, _ = _read_editor_form(client, path)
            weights[code] = {"id": tag_id, "path": path, "weight": values.get("weight", "")}
    except CatalogAdapterError as error:
        raise QuestionnaireAdapterError(str(error).replace("catalog", "questionnaire")) from None

    status_parser = _StatusParser()
    status_parser.feed(listing.text())
    status_parser.close()
    forms = parse_forms(listing.text())
    reopen_path = f"{ROOT}/reopen"
    has_reopen_form = any(form.method == "post" and client.path(form.action or listing.url) == client.path(reopen_path)
                          and form.csrf_token() for form in forms)
    return {"questions": questions, "weights": weights,
            "available": any(status in AVAILABLE_TEXT for status in status_parser.statuses),
            "canReopen": has_reopen_form}


def _question_index(inventory: dict) -> dict[str, dict]:
    return {question["key"]: question for question in inventory["questions"]}


def _option_index(question: dict) -> dict[str, dict]:
    return {option["key"]: option for option in question["options"]}


def _matches_decimal(left, right) -> bool:
    return _decimal_equal(left, right)


def _expected_target(option: dict, catalog_fixture: dict, catalog_inventory: dict) -> str | None:
    target = option.get("target")
    if target is None:
        return ""
    destination = _destination_map(catalog_fixture, catalog_inventory).get(target.get("key"))
    if destination is None or destination.get("kind") != target.get("kind"):
        return None
    return f"{target['kind']}:{destination['id']}"


def _question_matches(current: dict, desired: dict) -> bool:
    return (current["category"] == desired["category"]
            and current["answerType"] == desired["answerType"]
            and current["order"] == str(desired["order"])
            and current["active"] == desired["active"]
            and current["required"] == desired["required"]
            and current["prompts"] == desired["prompts"])


def _option_matches(current: dict, desired: dict, target_value: str | None) -> bool:
    if target_value is None:
        return False
    return (current["order"] == str(desired["order"])
            and current["active"] == desired["active"]
            and current["labels"] == desired["labels"]
            and current["target"] == target_value)


def _questionnaire_conflicts(fixture: dict, inventory: dict, catalog_inventory: dict) -> list[dict]:
    conflicts = []
    questions = _question_index(inventory)
    for desired in fixture["questions"]:
        current = questions.get(desired["key"])
        if current is None:
            for other in inventory["questions"]:
                if any(other["prompts"].get(language, "") == desired["prompts"][language]
                       for language in LANGUAGES):
                    conflicts.append({"blocking": True,
                                      "description": f"question title collision for {desired['key']}"})
            continue

        expected_options = {option["key"]: option for option in desired["options"]}
        actual_options = _option_index(current)
        for current_option in current["options"]:
            desired_option = expected_options.get(current_option["key"])
            if desired_option is None:
                conflicts.append({"blocking": True,
                                  "description": f"unexpected extra option on question {desired['key']}"})
                continue
            expected_codes = {mapping["tagCode"] for mapping in desired_option["mappings"]}
            if any(mapping["tagCode"] not in expected_codes for mapping in current_option["mappings"]):
                conflicts.append({"blocking": True,
                                  "description": f"unexpected scoring mapping on {desired['key']}/{desired_option['key']}"})

        for desired_option in desired["options"]:
            current_option = actual_options.get(desired_option["key"])
            if current_option is None:
                for other in current["options"]:
                    if any(other["labels"].get(language, "") == desired_option["labels"][language]
                           for language in LANGUAGES):
                        conflicts.append({"blocking": True,
                                          "description": f"option title collision for {desired['key']}/{desired_option['key']}"})

    for tag_code, expected in fixture["scoringWeights"].items():
        current = inventory["weights"].get(tag_code)
        if current and current["weight"].strip() and not _matches_decimal(current["weight"], expected):
            conflicts.append({"blocking": True,
                              "description": f"different global scoring weight for {tag_code}"})
    unique = {}
    for conflict in conflicts:
        unique[conflict["description"]] = conflict
    return list(unique.values())


def questionnaire_collisions(fixture: dict, inventory: dict, catalog_inventory: dict) -> list[dict]:
    """Expose collision checking to the CLI so it can preflight before sending writes."""
    return _questionnaire_conflicts(fixture, inventory, catalog_inventory)


def _state(current: dict | None, matches: bool) -> str:
    if current is None:
        return "create"
    return "skip" if matches else "update"


def print_questionnaire_plan(fixture: dict, inventory: dict, catalog_fixture: dict,
                             catalog_inventory: dict) -> list[dict]:
    conflicts = _questionnaire_conflicts(fixture, inventory, catalog_inventory)
    lines = ["Questionnaire plan (read-only):", "  Questions and options:"]
    current_questions = _question_index(inventory)
    for desired in fixture["questions"]:
        current = current_questions.get(desired["key"])
        question_state = _state(current, current is not None and _question_matches(current, desired))
        lines.append(f"    {question_state}: question {desired['key']}")
        actual_options = _option_index(current) if current else {}
        for desired_option in desired["options"]:
            current_option = actual_options.get(desired_option["key"])
            target_value = _expected_target(desired_option, catalog_fixture, catalog_inventory)
            option_state = _state(current_option, current_option is not None
                                  and _option_matches(current_option, desired_option, target_value))
            lines.append(f"      {option_state}: option {desired['key']}/{desired_option['key']}")
            actual_mappings = {mapping["tagCode"]: mapping for mapping in current_option["mappings"]} \
                if current_option else {}
            for desired_mapping in desired_option["mappings"]:
                mapping = actual_mappings.get(desired_mapping["tagCode"])
                mapping_state = ("create" if mapping is None else
                                 "skip" if _matches_decimal(mapping["weight"], desired_mapping["weight"])
                                 else "update")
                lines.append(
                    f"        {mapping_state}: mapping {desired_option['key']} -> {desired_mapping['tagCode']}")

    lines.append("  Global scoring weights (preserved during remove):")
    for tag_code, expected in fixture["scoringWeights"].items():
        current = inventory["weights"].get(tag_code)
        if current is None or not current["weight"].strip():
            state = "create after catalog stage"
        elif _matches_decimal(current["weight"], expected):
            state = "skip"
        else:
            state = "conflict"
        lines.append(f"    {state}: {tag_code} = {expected}")
    lines.append("  Typical profile (EN): Hiking, Moderate, Comfort, Family, Armenia -> three ranked tours.")
    lines.append("  No-match profile: select the four explicit zero-weight choices and No preference -> zero tours.")
    if conflicts:
        lines.append("  Conflicts:")
        lines.extend(f"    {conflict['description']}" for conflict in conflicts)
    else:
        lines.append("  Identity conflicts: none")
    for line in lines:
        print(line)
    return conflicts


def _run_submit(client, page_path: str, fields: list[tuple[str, str]], action_path: str | None = None,
                operation: str = "save"):
    try:
        return _submit(client, page_path, fields, action_path=action_path, operation=operation)
    except CatalogAdapterError as error:
        message = str(error).replace("catalog", "questionnaire")
        raise QuestionnaireAdapterError(message) from None


def _require_choice(choices: dict[str, set[str]], field: str, value: str) -> None:
    if value not in choices.get(field, set()):
        raise QuestionnaireAdapterError(
            "A required questionnaire value is not offered by the editor; no write was sent.")


def _question_fields(question: dict, active: bool | None = None, required: bool | None = None) -> list[tuple[str, str]]:
    return [("key", question["key"]), ("category", question["category"]),
            ("answerType", question["answerType"]), ("order", str(question["order"])),
            ("active", str(question["active"] if active is None else active).lower()),
            ("required", str(question["required"] if required is None else required).lower())] \
        + [(language.lower(), question["prompts"][language]) for language in LANGUAGES]


def _save_question(client, current: dict | None, desired: dict, active: bool, required: bool) -> None:
    path = current["path"] if current else f"{QUESTIONS}/0"
    _, _, _, choices = _read_editor_form(client, path)
    _require_choice(choices, "category", desired["category"])
    _require_choice(choices, "answerType", desired["answerType"])
    _run_submit(client, path, _question_fields(desired, active, required), action_path=path)


def _set_question_values(current: dict, desired: dict, active: bool, required: bool) -> None:
    current.update({"category": desired["category"], "answerType": desired["answerType"],
                    "order": str(desired["order"]), "active": active, "required": required,
                    "prompts": dict(desired["prompts"])})


def _target_value(option: dict, catalog_fixture: dict, catalog_inventory: dict) -> str:
    expected = _expected_target(option, catalog_fixture, catalog_inventory)
    if expected is None:
        raise QuestionnaireAdapterError("A questionnaire geographic target is unavailable in the catalog fixture.")
    return expected


def _option_fields(option: dict, target_value: str, region_question: bool) -> list[tuple[str, str]]:
    fields = [("key", option["key"]), ("order", str(option["order"])),
              ("active", str(option["active"]).lower())]
    fields.extend((language.lower(), option["labels"][language]) for language in LANGUAGES)
    if region_question:
        fields.append(("target", target_value))
    return fields


def _save_option(client, current: dict | None, question: dict, desired: dict, target_value: str,
                 region_question: bool) -> None:
    option_id = current["id"] if current else 0
    path = f"{question['path']}/options/{option_id}"
    _, _, _, choices = _read_editor_form(client, path)
    if region_question and target_value:
        _require_choice(choices, "target", target_value)
    _run_submit(client, path, _option_fields(desired, target_value, region_question), action_path=path)


def _set_option_values(current: dict, desired: dict, target_value: str) -> None:
    current.update({"order": str(desired["order"]), "active": desired["active"],
                    "labels": dict(desired["labels"]), "target": target_value})


def _tag_index(catalog_inventory: dict) -> dict[str, dict]:
    return {tag["code"]: tag for tag in catalog_inventory.get("tags", [])}


def _ensure_mappings(client, question: dict, option: dict, desired_option: dict,
                     tag_index: dict[str, dict], category: str) -> int:
    created = 0
    actual = {mapping["tagCode"]: mapping for mapping in option["mappings"]}
    for desired in desired_option["mappings"]:
        tag = tag_index.get(desired["tagCode"])
        if tag is None:
            raise QuestionnaireAdapterError("A questionnaire scoring tag is missing after the catalog stage.")
        if tag["category"] != category:
            raise QuestionnaireAdapterError("A questionnaire mapping tag has a different scoring category.")
        current = actual.get(desired["tagCode"])
        mapping_id = current["id"] if current else 0
        path = f"{option['path']}/mappings/{mapping_id}"
        if current and _matches_decimal(current["weight"], desired["weight"]):
            continue
        _, _, _, choices = _read_editor_form(client, path)
        _require_choice(choices, "tagId", str(tag["id"]))
        _run_submit(client, path, [("tagId", str(tag["id"])), ("weight", str(desired["weight"]))],
                    action_path=path)
        if current:
            current.update({"tagId": tag["id"], "tagCode": desired["tagCode"],
                            "weight": str(desired["weight"])})
        else:
            current = {"id": None, "tagId": tag["id"], "tagCode": desired["tagCode"],
                       "weight": str(desired["weight"])}
            option["mappings"].append(current)
            actual[desired["tagCode"]] = current
            created += 1
    return created


def _find_question(client, key: str, catalog_inventory: dict) -> dict:
    try:
        listing = _get_page(client, ROOT)
        for path, _ in _links(client, listing.text(), QUESTION_PATTERN):
            question_id = _id_from_path(path, QUESTION_PATTERN)
            _, _, values, _ = _read_editor_form(client, path)
            if values.get("key") == key:
                return _read_question_detail(client, path, question_id, listing.text(), catalog_inventory)
    except CatalogAdapterError as error:
        raise QuestionnaireAdapterError(str(error).replace("catalog", "questionnaire")) from None
    raise QuestionnaireAdapterError("A saved questionnaire question could not be found in the editor listing.")


def _refresh_question(client, question: dict, catalog_inventory: dict) -> dict:
    try:
        listing = _get_page(client, ROOT)
        return _read_question_detail(client, question["path"], question["id"], listing.text(), catalog_inventory)
    except CatalogAdapterError as error:
        raise QuestionnaireAdapterError(str(error).replace("catalog", "questionnaire")) from None


def _save_global_weights(client, fixture: dict, inventory: dict, catalog_inventory: dict) -> int:
    tag_index = _tag_index(catalog_inventory)
    created = 0
    for tag_code, expected in fixture["scoringWeights"].items():
        tag = tag_index.get(tag_code)
        if tag is None:
            raise QuestionnaireAdapterError("A questionnaire scoring tag is missing after the catalog stage.")
        current = inventory["weights"].get(tag_code)
        if current and current["weight"].strip():
            if not _matches_decimal(current["weight"], expected):
                raise QuestionnaireAdapterError(
                    f"Refusing to overwrite a different global scoring weight for {tag_code}.")
            continue
        path = f"{ROOT}/weights/{tag['id']}"
        for attempt in range(2):
            response, form, values, _ = _read_editor_form(client, path)
            if "weight" not in values or form.csrf_token() is None:
                raise QuestionnaireAdapterError(
                    "The questionnaire scoring-weight form did not match the editor contract.")
            latest = values.get("weight", "")
            if latest.strip():
                if not _matches_decimal(latest, expected):
                    raise QuestionnaireAdapterError(
                        f"Refusing to overwrite a different global scoring weight for {tag_code}.")
                inventory["weights"][tag_code] = {"id": tag["id"], "path": path, "weight": latest}
                break
            fields = [(name, value) for name, value in form.hidden_fields() if name != "weight"]
            fields.append(("weight", str(expected)))
            submitted = client.post_form(form.action or response.url, fields)
            if submitted.status == 409:
                if attempt == 0:
                    continue
                raise QuestionnaireAdapterError(
                    "The questionnaire editor state remained stale after one reread and retry.")
            if not 200 <= submitted.status < 300 or _view(submitted.text()).has_errors:
                raise QuestionnaireAdapterError("The questionnaire scoring-weight form rejected the fixture value.")
            inventory["weights"][tag_code] = {"id": tag["id"], "path": path, "weight": str(expected)}
            created += 1
            break
    return created


def _ensure_reopened(client, catalog_inventory: dict) -> bool:
    current = read_questionnaire(client, catalog_inventory)
    if current["available"]:
        return False
    if not current["canReopen"]:
        raise QuestionnaireAdapterError(
            "Questionnaire validation failed; the editor did not offer its valid reopen form.")
    try:
        _run_submit(client, ROOT, [], action_path=f"{ROOT}/reopen", operation="validate")
    except QuestionnaireAdapterError as error:
        if "stale" in str(error).lower():
            raise
        raise QuestionnaireAdapterError(
            "Questionnaire validation/reopen failed; review the fixture and required fields.") from None
    verified = read_questionnaire(client, catalog_inventory)
    if not verified["available"]:
        raise QuestionnaireAdapterError("Questionnaire validation/reopen did not make the definition available.")
    return True


def apply_questionnaire(client, fixture: dict, catalog_fixture: dict, catalog_inventory: dict) -> dict:
    """Apply fixture questions through the actual editor forms, then validate and reopen entry."""
    inventory = read_questionnaire(client, catalog_inventory)
    conflicts = _questionnaire_conflicts(fixture, inventory, catalog_inventory)
    if any(conflict.get("blocking") for conflict in conflicts):
        raise QuestionnaireAdapterError(
            "Questionnaire identity conflicts were found; no questionnaire writes were sent.")

    tag_index = _tag_index(catalog_inventory)
    for desired in fixture["questions"]:
        for option in desired["options"]:
            if desired["key"] == "traveler-region":
                _target_value(option, catalog_fixture, catalog_inventory)
            for mapping in option["mappings"]:
                tag = tag_index.get(mapping["tagCode"])
                if tag is None or tag["category"] != desired["category"]:
                    raise QuestionnaireAdapterError(
                        "A questionnaire scoring tag is unavailable or has the wrong category.")

    question_index = _question_index(inventory)
    created_questions = 0
    created_options = 0
    created_mappings = 0
    updated_items = 0

    for desired in fixture["questions"]:
        current = question_index.get(desired["key"])
        if current is None:
            _save_question(client, None, desired, False, False)
            current = _find_question(client, desired["key"], catalog_inventory)
            inventory["questions"].append(current)
            question_index[desired["key"]] = current
            created_questions += 1

        region_question = desired["key"] == "traveler-region"
        active_options = any(option["active"] for option in current["options"])
        staged_active = desired["active"]
        staged_required = desired["required"]
        if desired["required"] and desired["answerType"] != "DATE_OR_MONTH" and not active_options:
            staged_active = False
            staged_required = False
        if not _question_matches(current, {**desired, "active": staged_active, "required": staged_required}):
            _save_question(client, current, desired, staged_active, staged_required)
            _set_question_values(current, desired, staged_active, staged_required)
            updated_items += 1

        options = _option_index(current)
        for desired_option in desired["options"]:
            target_value = _target_value(desired_option, catalog_fixture, catalog_inventory) if region_question else ""
            current_option = options.get(desired_option["key"])
            if current_option is None:
                _save_option(client, None, current, desired_option, target_value, region_question)
                current = _refresh_question(client, current, catalog_inventory)
                question_index[desired["key"]] = current
                options = _option_index(current)
                current_option = options.get(desired_option["key"])
                if current_option is None:
                    raise QuestionnaireAdapterError("A questionnaire option was not created by the editor.")
                created_options += 1
            elif not _option_matches(current_option, desired_option, target_value):
                _save_option(client, current_option, current, desired_option, target_value, region_question)
                _set_option_values(current_option, desired_option, target_value)
                updated_items += 1

            created_mappings += _ensure_mappings(client, current, current_option, desired_option,
                                                 tag_index, desired["category"])

        if not _question_matches(current, desired):
            _save_question(client, current, desired, desired["active"], desired["required"])
            _set_question_values(current, desired, desired["active"], desired["required"])
            updated_items += 1

    created_weights = _save_global_weights(client, fixture, inventory, catalog_inventory)
    reopened = _ensure_reopened(client, catalog_inventory)
    return {"questions_created": created_questions, "options_created": created_options,
            "mappings_created": created_mappings, "items_updated": updated_items,
            "weights_created": created_weights, "definition_reopened": reopened}


def _question_owned_for_removal(question: dict, desired: dict) -> bool:
    expected_options = {option["key"]: option for option in desired["options"]}
    for current_option in question["options"]:
        expected = expected_options.get(current_option["key"])
        if expected is None:
            return False
        expected_codes = {mapping["tagCode"] for mapping in expected["mappings"]}
        if any(mapping["tagCode"] not in expected_codes for mapping in current_option["mappings"]):
            return False
    return True


def _delete_confirmation_form(client, path: str):
    try:
        response = _get_page(client, path)
    except CatalogAdapterError as error:
        raise QuestionnaireAdapterError(str(error).replace("catalog", "questionnaire")) from None
    form = next((candidate for candidate in parse_forms(response.text())
                 if candidate.method == "post"
                 and client.path(candidate.action or response.url) == client.path(path)), None)
    if form is None or form.csrf_token() is None:
        return False
    return True


def _question_exists(client, key: str) -> bool:
    try:
        listing = _get_page(client, ROOT)
        for path, _ in _links(client, listing.text(), QUESTION_PATTERN):
            _, _, values, _ = _read_editor_form(client, path)
            if values.get("key") == key:
                return True
    except CatalogAdapterError as error:
        raise QuestionnaireAdapterError(str(error).replace("catalog", "questionnaire")) from None
    return False


def remove_questionnaire(client, fixture: dict, catalog_fixture: dict, catalog_inventory: dict) -> dict:
    """Delete fixture questions using the app's per-question confirmation POST."""
    inventory = read_questionnaire(client, catalog_inventory)
    question_index = _question_index(inventory)
    removed = []
    retained = []
    for desired in reversed(fixture["questions"]):
        current = question_index.get(desired["key"])
        if current is None:
            continue
        if not _question_owned_for_removal(current, desired):
            retained.append(f"{desired['key']}: unexpected options or scoring mappings were present")
            continue
        delete_path = f"{current['path']}/delete"
        if not _delete_confirmation_form(client, delete_path):
            retained.append(f"{desired['key']}: the application did not offer its confirmation form")
            continue
        _run_submit(client, delete_path, [], action_path=delete_path, operation="delete")
        if _question_exists(client, desired["key"]):
            raise QuestionnaireAdapterError("A questionnaire question remained after confirmed deletion.")
        removed.append(desired["key"])
        question_index.pop(desired["key"], None)

    remaining = read_questionnaire(client, catalog_inventory)
    tags = _tag_index(catalog_inventory)
    retained_catalog_items = []
    for seeded_tag in catalog_fixture.get("tags", []):
        tag_code = seeded_tag["code"]
        tag = tags.get(tag_code)
        if tag is None:
            continue
        reasons = []
        weight = remaining["weights"].get(tag_code)
        if weight and weight["weight"].strip():
            reasons.append("preserved global scoring weight")
        if any(mapping["tagCode"] == tag_code
               for question in remaining["questions"]
               for option in question["options"]
               for mapping in option["mappings"]):
            reasons.append("retained questionnaire mapping")
        tag_id = str(tag["id"])
        if any(tag_id in tour["tagIds"] for tour in catalog_inventory.get("tours", [])):
            reasons.append("tour tag assignment")
        if reasons:
            retained_catalog_items.append({"code": tag_code, "reasons": reasons})
    return {"removed_questions": removed, "retained_questions": retained,
            "retained_catalog_items": retained_catalog_items}
