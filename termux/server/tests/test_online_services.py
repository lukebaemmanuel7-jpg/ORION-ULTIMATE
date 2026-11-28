import io
import unittest
from unittest.mock import patch

from modules.online_services import _DuckParser, rechercher_web, traduire_local


class OnlineServicesTests(unittest.TestCase):
    def test_parser_keeps_titles_urls_and_snippets(self):
        html = """
        <a class="result__a" href="https://example.org/a">Premier résultat</a>
        <div class="result__snippet">Résumé numéro un.</div>
        <a class="result__a" href="https://example.org/b">Deuxième résultat</a>
        <div class="result__snippet">Résumé numéro deux.</div>
        """
        parser = _DuckParser()
        parser.feed(html)
        parser.close()
        self.assertEqual(len(parser.items), 2)
        self.assertEqual(parser.items[0]["title"], "Premier résultat")
        self.assertEqual(parser.items[0]["snippet"], "Résumé numéro un.")
        self.assertEqual(parser.items[1]["url"], "https://example.org/b")

    def test_search_rejects_empty_query_without_network(self):
        with self.assertRaises(ValueError):
            rechercher_web(" ")

    def test_search_parses_mocked_html(self):
        html = b'<a class="result__a" href="https://example.org/">Exemple</a><div class="result__snippet">Un extrait.</div>'
        response = io.BytesIO(html)
        response.__enter__ = lambda: response
        response.__exit__ = lambda *args: None
        with patch("modules.online_services.urlopen", return_value=response):
            result = rechercher_web("orion test", 3)
        self.assertEqual(result[0]["title"], "Exemple")
        self.assertEqual(result[0]["snippet"], "Un extrait.")

    def test_translation_rejects_same_source_and_target(self):
        with self.assertRaises(ValueError):
            traduire_local("Bonjour", "fr", "fr")


if __name__ == "__main__":
    unittest.main()
