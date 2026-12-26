import re
import unittest
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[3]
FORK_KT = ROOT / "fork/src/androidMain/kotlin/at/quickme/element/Fork.kt"
BUILD_TIME_CONFIG = ROOT / "plugins/src/main/kotlin/config/BuildTimeConfig.kt"


def _string_field(source, name):
    match = re.search(rf'\bval\s+{name}\s*:\s*String\?\s*=\s*(null|"([^"]*)")', source)
    if not match:
        raise AssertionError(f"Could not find {name} in {BUILD_TIME_CONFIG}")
    return match.group(2)


def _reverse_dns_match(host, reverse_dns):
    host_parts = list(reversed(host.split(".")))
    dns_parts = reverse_dns.split(".")
    return dns_parts[: len(host_parts)] == host_parts


def _is_subdomain(host, candidate):
    host_parts = list(reversed(host.split(".")))
    candidate_parts = list(reversed(candidate.split(".")))
    return candidate_parts[: len(host_parts)] == host_parts


class ForkConfigTest(unittest.TestCase):
    def test_fork_version_is_http_header_ascii(self):
        source = FORK_KT.read_text(encoding="utf-8")
        match = re.search(r'fun\s+forkVersion\([^)]*\)\s*:\s*String\s*=\s*"([^"]*)"', source)
        self.assertIsNotNone(match, "Expected single-expression forkVersion in Fork.kt")
        template = match.group(1)
        rendered = template.replace("$nativeVersion", "26.12.2-nightly.1798248332").replace("$revision", "195ac8e9")
        invalid = [ch for ch in rendered if not (0x20 <= ord(ch) <= 0x7E)]
        self.assertEqual(invalid, [], f"forkVersion must produce printable ASCII for User-Agent headers, got {rendered!r}")

    def test_oauth_redirect_scheme_matches_client_metadata_host(self):
        source = BUILD_TIME_CONFIG.read_text(encoding="utf-8")
        scheme_base = _string_field(source, "METADATA_HOST_REVERSED") or "io.element.android"
        client_uri = _string_field(source, "URL_WEBSITE") or "https://element.io"
        client_host = urlparse(client_uri).hostname
        self.assertIsNotNone(client_host)

        # Keep the fork's callback scheme distinct from official Element X.
        self.assertNotEqual(scheme_base, "io.element.android")

        for suffix in ("", ".nightly", ".debug"):
            scheme = f"{scheme_base}{suffix}"
            self.assertTrue(
                _reverse_dns_match(client_host, scheme),
                f"OAuth redirect scheme {scheme!r} does not reverse-DNS match client_uri host {client_host!r}",
            )

        for field, default in (
            ("URL_LOGO", "https://element.io/mobile-icon.png"),
            ("URL_ACCEPTABLE_USE", "https://element.io/acceptable-use-policy-terms"),
            ("URL_POLICY", "https://element.io/privacy"),
        ):
            uri = _string_field(source, field) or default
            host = urlparse(uri).hostname
            self.assertIsNotNone(host)
            self.assertTrue(
                _is_subdomain(client_host, host),
                f"{field}={uri!r} host {host!r} does not match client_uri host {client_host!r}",
            )
