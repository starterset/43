"""Browser-like, same-origin HTTP session built only from the Python standard library."""

from dataclasses import dataclass, field
from http.client import HTTPException
from http.cookiejar import CookieJar
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode, urljoin, urlsplit
from urllib.request import (HTTPCookieProcessor, HTTPRedirectHandler, Request,
                            build_opener)


class HttpClientError(Exception):
    """An HTTP failure with a message safe to show to an operator."""


@dataclass(frozen=True)
class HttpResponse:
    status: int
    url: str
    headers: object = field(repr=False)
    body: bytes = field(repr=False)

    def text(self) -> str:
        charset = None
        if hasattr(self.headers, "get_content_charset"):
            charset = self.headers.get_content_charset()
        return self.body.decode(charset or "utf-8", errors="replace")


def _origin(url: str) -> tuple[str, str, int | None]:
    try:
        parsed = urlsplit(url)
    except ValueError:
        raise HttpClientError("The application URL is invalid.") from None
    if parsed.username is not None or parsed.password is not None:
        raise HttpClientError("Application URLs must not contain credentials.")
    try:
        port = parsed.port
    except ValueError:
        raise HttpClientError("The application URL is invalid.") from None
    scheme = parsed.scheme.lower()
    host = (parsed.hostname or "").lower()
    if scheme not in {"http", "https"} or not host:
        raise HttpClientError("The application URL must use HTTP or HTTPS and include a host.")
    return scheme, host, port if port is not None else (443 if scheme == "https" else 80)


class _SameOriginRedirectHandler(HTTPRedirectHandler):
    def __init__(self, origin: tuple[str, str, int | None]) -> None:
        super().__init__()
        self.origin = origin

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        try:
            if _origin(newurl) != self.origin:
                return None
        except HttpClientError:
            return None
        return super().redirect_request(req, fp, code, msg, headers, newurl)


class HttpClient:
    def __init__(self, base_url: str, timeout: float = 15.0) -> None:
        try:
            parsed = urlsplit(base_url)
        except ValueError:
            raise HttpClientError("The application URL is invalid.") from None
        if parsed.username is not None or parsed.password is not None or parsed.query or parsed.fragment:
            raise HttpClientError("The application URL must not contain credentials, a query, or a fragment.")
        origin = _origin(base_url)
        self.base_url = base_url.rstrip("/") + "/"
        self.timeout = timeout
        self.cookies = CookieJar()
        self.opener = build_opener(HTTPCookieProcessor(self.cookies), _SameOriginRedirectHandler(origin))
        self._origin = origin

    def url(self, path_or_url: str) -> str:
        try:
            url = urljoin(self.base_url, path_or_url.lstrip("/"))
        except ValueError:
            raise HttpClientError("The requested application URL is invalid.") from None
        if _origin(url) != self._origin:
            raise HttpClientError("The requested URL is outside the application host.")
        return url

    def path(self, path_or_url: str) -> str:
        return urlsplit(self.url(path_or_url)).path

    def get(self, path_or_url: str) -> HttpResponse:
        return self.request("GET", path_or_url)

    def post_form(self, path_or_url: str, fields: list[tuple[str, str]]) -> HttpResponse:
        body = urlencode(fields).encode("utf-8")
        return self.request("POST", path_or_url, body,
                            {"Content-Type": "application/x-www-form-urlencoded"})

    def request(self, method: str, path_or_url: str, body: bytes | None = None,
                headers: dict[str, str] | None = None) -> HttpResponse:
        url = self.url(path_or_url)
        request_headers = {"Accept": "text/html,application/xhtml+xml", "User-Agent": "dev-content-seeder/1.0"}
        if headers:
            request_headers.update(headers)
        request = Request(url, data=body, headers=request_headers, method=method)
        try:
            with self.opener.open(request, timeout=self.timeout) as response:
                return HttpResponse(response.status, response.geturl(), response.headers, response.read())
        except HTTPError as error:
            try:
                response_body = error.read()
            finally:
                error.close()
            return HttpResponse(error.code, error.geturl(), error.headers, response_body)
        except (URLError, TimeoutError, OSError, ValueError, HTTPException):
            raise HttpClientError("Could not complete the HTTP request to the application.") from None
