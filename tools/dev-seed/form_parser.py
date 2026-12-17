"""Small HTML form and editor-list parsers for the development seeder."""

import re
from dataclasses import dataclass
from html.parser import HTMLParser
from urllib.parse import urlsplit


@dataclass(frozen=True)
class FormInput:
    name: str
    value: str
    input_type: str


@dataclass(frozen=True)
class HtmlForm:
    action: str
    method: str
    inputs: tuple[FormInput, ...]

    def has_input(self, name: str) -> bool:
        return any(field.name == name for field in self.inputs)

    def hidden_fields(self) -> list[tuple[str, str]]:
        return [(field.name, field.value) for field in self.inputs if field.input_type == "hidden"]

    def csrf_token(self) -> str | None:
        return next((field.value for field in self.inputs
                     if field.input_type == "hidden" and field.name == "_csrf" and field.value), None)


@dataclass(frozen=True)
class EditorPageSummary:
    listed_items: int
    fixed_page_keys: int


class _FormParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.forms: list[HtmlForm] = []
        self._form_attrs: dict[str, str] | None = None
        self._inputs: list[FormInput] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        attributes = {name.lower(): value or "" for name, value in attrs}
        if tag.lower() == "form":
            self._finish_form()
            self._form_attrs = attributes
            self._inputs = []
        elif tag.lower() == "input" and self._form_attrs is not None:
            name = attributes.get("name", "")
            if name:
                self._inputs.append(FormInput(name, attributes.get("value", ""),
                                              attributes.get("type", "text").lower()))

    def handle_startendtag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        self.handle_starttag(tag, attrs)
        if tag.lower() == "form":
            self._finish_form()

    def handle_endtag(self, tag: str) -> None:
        if tag.lower() == "form":
            self._finish_form()

    def _finish_form(self) -> None:
        if self._form_attrs is None:
            return
        self.forms.append(HtmlForm(self._form_attrs.get("action", ""),
                                   self._form_attrs.get("method", "get").lower(),
                                   tuple(self._inputs)))
        self._form_attrs = None
        self._inputs = []


def parse_forms(markup: str) -> list[HtmlForm]:
    parser = _FormParser()
    parser.feed(markup)
    parser.close()
    parser._finish_form()
    return parser.forms


class _EditorPageParser(HTMLParser):
    _page_path = re.compile(r"/staff/editor/pages/(about|contacts)/translations/(?:HY|EN|RU)$")

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.listed_items = 0
        self.fixed_page_keys: set[str] = set()

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        attributes = {name.lower(): value or "" for name, value in attrs}
        classes = set(attributes.get("class", "").split())
        if "editor-row" in classes:
            self.listed_items += 1
        if tag.lower() == "a":
            path = urlsplit(attributes.get("href", "")).path
            match = self._page_path.search(path)
            if match:
                self.fixed_page_keys.add(match.group(1))


def summarize_editor_page(markup: str) -> EditorPageSummary:
    parser = _EditorPageParser()
    parser.feed(markup)
    parser.close()
    return EditorPageSummary(parser.listed_items, len(parser.fixed_page_keys))
