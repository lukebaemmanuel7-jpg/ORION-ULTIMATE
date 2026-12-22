import sys
import unittest
from pathlib import Path
import sys
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "server"))

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_conversation import analyze
from orion_web_research import (
    BingRssProvider, CompositeSearchProvider, DuckDuckGoHtmlProvider, GoogleCustomSearchProvider, SearchHit, WebResearchService, _DuckDuckGoResultParser,
    canonicalize_url, may_save_knowledge, plan_query, should_fallback_to_web, source_tier,
)


class FakeBingResponse:
    status = 200
    headers = {"Content-Type": "application/rss+xml; charset=utf-8"}

    def __init__(self, body):
        self.body = body

    def read(self, limit):
        return self.body[:limit]

    def close(self):
        return None


class FakeBingOpener:
    def __init__(self, body):
        self.body = body
        self.requested_url = None

    def open(self, request, timeout):
        self.requested_url = request.full_url
        return FakeBingResponse(self.body)


class FakeProvider:
    def __init__(self, provider_id):
        self.provider_id = provider_id

    def search(self, query, limit):
        return [
            SearchHit(f"https://{self.provider_id}.example/{index}", f"{self.provider_id} {index}", "snippet", self.provider_id)
            for index in range(min(limit, 2))
        ]


class WebResearchTests(unittest.TestCase):
    def test_bing_rss_provider_parses_bounded_search_results(self):
        body = b"""<?xml version="1.0"?><rss><channel>
        <item><title>Resultat un</title><link>https://example.org/one</link><description>Extrait un</description><pubDate>Tue, 22 Dec 2026 00:00:00 GMT</pubDate></item>
        </channel></rss>"""
        opener = FakeBingOpener(body)
        provider = BingRssProvider(opener=opener)
        results = provider.search("ondes radio", 5)
        self.assertEqual(1, len(results))
        self.assertEqual("bing-rss", results[0].provider_id)
        self.assertIn("format=rss", opener.requested_url)

    def test_composite_search_provider_interleaves_independent_sources(self):
        provider = CompositeSearchProvider([FakeProvider("duckduckgo"), FakeProvider("bing")])
        results = provider.search("science", 4)
        self.assertEqual(
            ["duckduckgo", "bing", "duckduckgo", "bing"],
            [item.provider_id for item in results],
        )

    def test_query_planner_bounds_and_extracts_query(self):
        self.assertEqual("la 5G en Afrique", plan_query("Recherche sur le web : la 5G en Afrique"))
        self.assertIsNone(plan_query("Cherche sur internet"))
        self.assertIsNone(plan_query("x" * 500))
        self.assertEqual(
            "La 5G en Afrique",
            plan_query("Cherche sur internet\nPrécision utilisateur : La 5G en Afrique"),
        )

    def test_url_policy_rejects_unsafe_targets(self):
        self.assertIsNotNone(canonicalize_url("https://example.org/page?utm_source=x"))
        for url in ("http://example.org", "file:///etc/passwd",
                    "https://user:pass@example.org", "https://127.0.0.1/admin",
                    "https://localhost/admin", "https://example.org:8443/",
                    "https://2130706433/admin", "https://0177.0.0.1/admin"):
            self.assertIsNone(canonicalize_url(url))
        self.assertIsNone(canonicalize_url("https://example.org/", ["8.8.8.8", "127.0.0.1"]))

    def test_canonicalization_removes_trackers_and_fragment(self):
        self.assertEqual(
            "https://example.org/path?id=2",
            canonicalize_url("https://Example.org/path?utm_campaign=a&id=2#section"),
        )

    def test_results_are_ranked_deduplicated_bounded_and_cached(self):
        now = [100.0]

        class Provider:
            provider_id = "test"

            def search(self, query, limit):
                return [
                    SearchHit("https://example.org/5g?utm_source=x", "5G mobile networks",
                              "5G network deployment and mobile connectivity.", "test"),
                    SearchHit("https://example.org/5g", "5G mobile networks",
                              "5G network deployment and mobile connectivity.", "test"),
                    SearchHit("https://example.net/food", "Cooking", "Vegetable recipe.", "test"),
                ]

        service = WebResearchService(Provider(), clock=lambda: now[0])
        first = service.search("5G mobile network")
        self.assertEqual(2, len(first.results))
        self.assertGreaterEqual(first.results[0].relevance, first.results[-1].relevance)
        self.assertFalse(first.from_cache)
        cached = service.search("5G mobile network")
        self.assertTrue(cached.from_cache)
        self.assertIsNotNone(cached.evidence)
        now[0] += 400
        self.assertFalse(service.search("5G mobile network").from_cache)

    def test_duckduckgo_parser_extracts_title_snippet_and_target_url(self):
        parser = _DuckDuckGoResultParser()
        parser.feed("""
            <div class="result">
              <a class="result__a" href="https://html.duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.org%2F5g">5G networks</a>
              <div class="result__snippet">Mobile <b>5G</b> network coverage.</div>
            </div>
        """)
        self.assertEqual("https://example.org/5g", parser.results[0]["url"])
        self.assertEqual("5G networks", parser.results[0]["title"])
        self.assertIn("Mobile 5G network", parser.results[0]["snippet"])

    def test_provider_has_fixed_https_origin_and_bounded_settings(self):
        provider = DuckDuckGoHtmlProvider()
        self.assertEqual("https://html.duckduckgo.com/html/", provider.ENDPOINT)
        with self.assertRaises(ValueError):
            DuckDuckGoHtmlProvider(timeout_seconds=99)

    def test_google_provider_uses_safe_bounded_json_search(self):
        from urllib.parse import urlsplit, parse_qs

        class Response:
            status = 200
            headers = {"Content-Type": "application/json; charset=utf-8"}
            def __enter__(self): return self
            def __exit__(self, *_args): pass
            def read(self, size):
                return b'{"items":[{"title":"5G","link":"https://itu.int/5g","snippet":"ITU 5G report"}]}'

        class Opener:
            def __init__(self): self.request = None; self.timeout = None
            def open(self, request, timeout):
                self.request, self.timeout = request, timeout
                return Response()

        opener = Opener()
        now = [10.0]
        provider = GoogleCustomSearchProvider(
            "test-key", "test-cx", opener=opener, clock=lambda: now[0]
        )
        hits = provider.search("5G networks", 3)
        self.assertEqual(1, len(hits))
        self.assertEqual("google-custom-search", hits[0].provider_id)
        params = parse_qs(urlsplit(opener.request.full_url).query)
        self.assertEqual(["3"], params["num"])
        self.assertEqual(["active"], params["safe"])
        self.assertEqual(6.0, opener.timeout)
        with self.assertRaises(ValueError):
            provider.search("5G", 6)
        with self.assertRaises(RuntimeError):
            provider.search("5G networks", 3)
        now[0] += 1.5
        self.assertEqual(1, len(provider.search("5G networks", 3)))

    def test_institutional_sources_rank_above_general_results(self):
        self.assertEqual("institutional", source_tier("https://www.itu.int/5g"))
        self.assertEqual("institutional", source_tier("https://example.gov/report"))
        self.assertEqual("reference", source_tier("https://fr.wikipedia.org/wiki/5G"))
        self.assertEqual("general", source_tier("https://example.com/5g"))

    def test_service_caps_provider_results_to_five(self):
        class Provider:
            provider_id = "test"
            def __init__(self): self.requested = None
            def search(self, query, limit):
                self.requested = limit
                return [SearchHit(f"https://example{i}.com/topic", f"Topic {i}",
                                  f"Topic information {i}", "test") for i in range(1, 10)]
        provider = Provider()
        response = WebResearchService(provider).search("Topic information")
        self.assertEqual(5, provider.requested)
        self.assertLessEqual(len(response.results), 5)

    def test_fallback_is_selective_and_protects_personal_or_action_intents(self):
        self.assertTrue(should_fallback_to_web(analyze("Explique la 5G"), "Je ne sais pas."))
        self.assertTrue(should_fallback_to_web(analyze("Quel est le prix actuel du carburant ?"), "Réponse locale."))
        self.assertFalse(should_fallback_to_web(analyze("Que sais-tu de moi ?"), "Je ne sais pas."))
        self.assertFalse(should_fallback_to_web(analyze("Envoie ce message"), "Je ne sais pas."))
        self.assertTrue(should_fallback_to_web(analyze("Fais une recherche avec des sources fiables sur la 5G"), "Réponse locale."))
        self.assertTrue(should_fallback_to_web(analyze("Trouve des études scientifiques sur la 5G"), "Réponse locale."))

    def test_save_requires_opt_in_or_selection_and_relevance(self):
        self.assertFalse(may_save_knowledge(0.9, False, False))
        self.assertTrue(may_save_knowledge(0.9, True, False))
        self.assertTrue(may_save_knowledge(0.9, False, True))
        self.assertFalse(may_save_knowledge(0.1, True, True))



    def test_knowledge_acquisition_persists_only_selected_results(self):
        from orion_web_research import KnowledgeAcquisitionCoordinator

        class MemorySink:
            knowledge_auto_save_enabled = False

            def __init__(self):
                self.saved = []

            def remember_web_research(self, result, *, explicitly_selected):
                if explicitly_selected:
                    self.saved.append(result.fingerprint)
                    return True
                return False

        class Provider:
            provider_id = "test"

            def search(self, query, limit):
                return [
                    SearchHit("https://example.org/a", "5G networks", "Mobile 5G deployment.", "test"),
                    SearchHit("https://example.net/b", "Other topic", "Different subject.", "test"),
                ]

        response = WebResearchService(Provider()).search("5G networks")
        sink = MemorySink()
        coordinator = KnowledgeAcquisitionCoordinator(sink)
        selected = {response.results[0].fingerprint}
        self.assertEqual(1, coordinator.acquire(response.results, selected))
        self.assertEqual([response.results[0].fingerprint], sink.saved)


    def test_fallback_policy_is_selective_and_respects_sensitive_intents(self):
        self.assertTrue(should_fallback_to_web(analyze("Explique la 5G"), "Je ne sais pas."))
        self.assertTrue(should_fallback_to_web(analyze("Quel est le prix actuel ?"), "Réponse locale."))
        self.assertFalse(should_fallback_to_web(analyze("Que sais-tu de moi ?"), "Je ne sais pas."))
        self.assertFalse(should_fallback_to_web(analyze("Envoie ce message"), "Je ne sais pas."))
        self.assertFalse(should_fallback_to_web(analyze("Résume ce texte"), "Je ne sais pas."))
        self.assertFalse(should_fallback_to_web(analyze("Quelle est la dernière information sur moi ?"), "Je ne sais pas."))
        self.assertFalse(should_fallback_to_web(analyze("Quelle heure est-il ?"), "Je ne sais pas."))
        # Sensitive and summarization requests must never be sent to web fallback,
        # even when their wording contains freshness/price terms.
        self.assertFalse(should_fallback_to_web(
            analyze("Explique le prix actuel de mon compte bancaire"), "Je ne sais pas."
        ))
        self.assertFalse(should_fallback_to_web(
            analyze("Résume les dernières actualités"), "Je ne sais pas."
        ))

    def test_url_policy_rejects_oversized_and_control_character_urls(self):
        self.assertIsNone(canonicalize_url("https://example.org/" + "a" * 5000))
        self.assertIsNone(canonicalize_url("https://example.org/path\nInjected: true"))


    def test_web_orchestrator_combines_search_and_explicit_knowledge_selection(self):
        from orion_web_research import WebResearchOrchestrator

        class Provider:
            provider_id = "test"

            def search(self, query, limit):
                return [SearchHit("https://example.org/5g", "5G networks",
                                  "Mobile 5G deployment and coverage.", "test")]

        class MemorySink:
            knowledge_auto_save_enabled = False

            def __init__(self):
                self.saved = []

            def remember_web_research(self, result, *, explicitly_selected):
                if explicitly_selected:
                    self.saved.append(result.fingerprint)
                    return True
                return False

        sink = MemorySink()
        orchestrator = WebResearchOrchestrator(WebResearchService(Provider()), sink)
        first = orchestrator.search("5G networks")
        self.assertEqual(0, first.saved_count)
        selected = {first.response.results[0].fingerprint}
        second = orchestrator.search("5G networks", selected)
        self.assertEqual(1, second.saved_count)
        self.assertEqual(1, len(sink.saved))

if __name__ == "__main__":
    unittest.main()
