import sys
import unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from orion_web_evidence import EvidenceLevel, Freshness, assess_evidence, max_age_for
from orion_web_research import ResearchResult


class WebEvidenceTests(unittest.TestCase):
    def result(self, host="example.org", provider="provider-a", published=900):
        return ResearchResult(f"https://{host}/article", f"https://{host}/article",
                              "Topic", "Relevant snippet", provider, .8, "a" * 64,
                              1000, published)

    def test_requires_domain_diversity_for_multiple_domain_signal(self):
        one = assess_evidence("topic", [self.result(), self.result()], 1000)
        two = assess_evidence("topic", [self.result(), self.result("example.net", "provider-b")], 1000)
        self.assertEqual(EvidenceLevel.SINGLE_DOMAIN, one.level)
        self.assertEqual(EvidenceLevel.MULTIPLE_DOMAINS, two.level)

    def test_reports_undated_stale_and_future_dates(self):
        self.assertEqual(Freshness.UNDATED, assess_evidence("today price", [self.result(published=None)], 1000).freshness)
        self.assertEqual(Freshness.STALE, assess_evidence("today price", [self.result(published=1)], 1000, 100).freshness)
        self.assertEqual(Freshness.UNKNOWN, assess_evidence("topic", [self.result(published=999999)], 1000).freshness)

    def test_mixed_freshness_and_iso_dates_are_reported(self):
        current = self.result(published="2026-11-29T15:00:00Z")
        stale = self.result(host="example.net", published="2020-01-01")
        assessment = assess_evidence("today price", [current, stale], 1795964700, 1000)
        self.assertEqual(Freshness.MIXED, assessment.freshness)

    def test_empty_evidence_has_warnings(self):
        assessment = assess_evidence("topic", [], 1000)
        self.assertEqual(EvidenceLevel.INSUFFICIENT, assessment.level)
        self.assertEqual(Freshness.UNKNOWN, assessment.freshness)
        self.assertTrue(assessment.warnings)

    def test_time_sensitive_queries_get_shorter_freshness_window(self):
        self.assertLess(max_age_for("prix actuel"), max_age_for("histoire antique"))


if __name__ == "__main__":
    unittest.main()
