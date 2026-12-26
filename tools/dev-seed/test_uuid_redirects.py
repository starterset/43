"""Regression tests for UUID resource paths in the development seeder."""

import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread

from catalog_adapter import (ID_PATTERNS, CatalogAdapterError, _collisions, _create_pattern,
                             _id_from_path)
from content_adapter import BLOG_PATTERN, SERVICE_PATTERN, _create_service
from http_client import HttpClient
from questionnaire_adapter import QUESTION_PATTERN, WEIGHT_PATTERN

PUBLIC_ID = "2f7b8e4a-0d2f-4d3e-8a5d-6e9a1f2c3b4d"
SERVICE_PATH = f"/staff/editor/services/{PUBLIC_ID}"


class _RedirectHandler(BaseHTTPRequestHandler):
    requests: list[tuple[str, str]] = []

    def do_GET(self) -> None:
        type(self).requests.append(("GET", self.path))
        if self.path == "/staff/editor/services/new":
            markup = ('<form method="post" action="/staff/editor/services">'
                      '<input type="hidden" name="_csrf" value="test-token"></form>')
            self._respond(200, markup)
        elif self.path == SERVICE_PATH:
            markup = (f'<form method="post" action="{self.path}">'
                      '<input type="hidden" name="_csrf" value="test-token">'
                      '<input type="hidden" name="revision" value="1">'
                      '<input name="serviceKey" value="dev-uuid-redirect">'
                      '<input name="order" value="7"></form>')
            self._respond(200, markup)
        elif self.path.startswith(f"{SERVICE_PATH}/translations/"):
            markup = (f'<form method="post" action="{self.path}">'
                      '<input type="hidden" name="_csrf" value="test-token">'
                      '<input name="title" value="Seeded service"></form>')
            self._respond(200, markup)
        else:
            self._respond(404, "not found")

    def do_POST(self) -> None:
        type(self).requests.append(("POST", self.path))
        self.rfile.read(int(self.headers.get("Content-Length", "0")))
        self.send_response(303)
        self.send_header("Location", SERVICE_PATH)
        self.end_headers()

    def _respond(self, status: int, body: str) -> None:
        encoded = body.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(encoded)))
        self.end_headers()
        self.wfile.write(encoded)

    def log_message(self, format: str, *args) -> None:
        pass


class UuidRedirectTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), _RedirectHandler)
        cls.thread = Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()
        cls.base_url = f"http://127.0.0.1:{cls.server.server_port}"

    @classmethod
    def tearDownClass(cls) -> None:
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join()

    def testCreateRedirectWithPublicUuidContinuesOnCreatedService(self) -> None:
        _RedirectHandler.requests.clear()

        service = _create_service(HttpClient(self.base_url), {"serviceKey": "dev-uuid-redirect", "order": 7})

        self.assertEqual(PUBLIC_ID, service["id"])
        self.assertEqual(SERVICE_PATH, service["path"])
        self.assertIn(("GET", SERVICE_PATH), _RedirectHandler.requests)
        for language in ("HY", "EN", "RU"):
            self.assertIn(("GET", f"{SERVICE_PATH}/translations/{language}"), _RedirectHandler.requests)

    def testEditorResourcePathsAcceptPublicUuids(self) -> None:
        region_path = f"/staff/editor/destinations/{PUBLIC_ID}"
        country_path = f"{region_path}/countries/{PUBLIC_ID}"
        cases = (
            (ID_PATTERNS["tag"], f"/staff/editor/tags/{PUBLIC_ID}", 1),
            (ID_PATTERNS["region"], region_path, 1),
            (ID_PATTERNS["country"], country_path, 2),
            (ID_PATTERNS["subregion"], f"{country_path}/subregions/{PUBLIC_ID}", 3),
            (ID_PATTERNS["tour"], f"/staff/editor/tours/{PUBLIC_ID}", 1),
            (_create_pattern("region"), region_path, 1),
            (_create_pattern("country", region_path), f"{region_path}/countries/{PUBLIC_ID}", 1),
            (_create_pattern("subregion", country_path), f"{country_path}/subregions/{PUBLIC_ID}", 1),
            (SERVICE_PATTERN, SERVICE_PATH, 1),
            (BLOG_PATTERN, f"/staff/editor/blog/{PUBLIC_ID}", 1),
            (QUESTION_PATTERN, f"/staff/editor/questionnaire/questions/{PUBLIC_ID}", 1),
            (WEIGHT_PATTERN, f"/staff/editor/questionnaire/weights/{PUBLIC_ID}", 1),
        )
        for pattern, path, group in cases:
            with self.subTest(path=path):
                self.assertEqual(PUBLIC_ID, _id_from_path(path, pattern, group))

    def testNumericResourcePathsAreNotAcceptedAsPublicIds(self) -> None:
        with self.assertRaises(CatalogAdapterError):
            _id_from_path("/staff/editor/services/42", SERVICE_PATTERN)

    def testSameNameAcrossDestinationKindsIsNotAnIdentityConflict(self) -> None:
        region_id = "2f7b8e4a-0d2f-4d3e-8a5d-6e9a1f2c3b4d"
        country_id = "3f7b8e4a-0d2f-4d3e-8a5d-6e9a1f2c3b4d"
        name = "Հայաստան"
        country = {"key": "dev-country-armenia", "names": {"HY": name}, "subregions": []}
        region = {"key": "dev-region-armenia", "names": {"HY": name}, "countries": [country]}
        fixture = {"tags": [], "destinations": [region], "tours": []}
        inventory = {
            "tags": [],
            "destinations": [
                {"kind": "region", "id": region_id, "names": {"HY": name}},
                {"kind": "country", "id": country_id, "region_id": region_id, "names": {"HY": name}},
            ],
            "tours": [],
        }

        self.assertEqual([], _collisions(fixture, inventory))

    def testDuplicateDestinationWithinSameKindIsStillAnIdentityConflict(self) -> None:
        name = "Հայաստան"
        region = {"key": "dev-region-armenia", "names": {"HY": name}, "countries": []}
        fixture = {"tags": [], "destinations": [region], "tours": []}
        inventory = {
            "tags": [],
            "destinations": [
                {"kind": "region", "id": "2f7b8e4a-0d2f-4d3e-8a5d-6e9a1f2c3b4d", "names": {"HY": name}},
                {"kind": "region", "id": "3f7b8e4a-0d2f-4d3e-8a5d-6e9a1f2c3b4d", "names": {"HY": name}},
            ],
            "tours": [],
        }

        conflicts = _collisions(fixture, inventory)

        self.assertEqual(["destination identity dev-region-armenia (region)"],
                         [conflict["description"] for conflict in conflicts])


if __name__ == "__main__":
    unittest.main()
