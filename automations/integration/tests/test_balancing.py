import unittest
from uuid import uuid4

from automations.integration.application.balancing import Route, verify_window


class BalancingContractTest(unittest.TestCase):
    origin = "https://fleet.test"

    def probes(self, *targets):
        return [Route(self.origin, uuid4(), target) for target in targets]

    def test_distribution_survival_and_replacement_without_fixed_order(self):
        verify_window(self.origin, frozenset({"a", "b"}), self.probes("b", "b", "a"))
        verify_window(self.origin, frozenset({"b"}), self.probes("b", "b"))
        verify_window(self.origin, frozenset({"b", "c"}), self.probes("c", "b"))

    def test_rejects_reuse_across_phases(self):
        probes = self.probes("a", "b")
        seen = verify_window(self.origin, frozenset({"a", "b"}), probes)
        with self.assertRaises(ValueError):
            verify_window(self.origin, frozenset({"b"}), probes[1:], seen)

    def test_rejects_plain_http_and_management_paths(self):
        for origin in ("http://fleet.test", "https://fleet.test/actuator"):
            with self.subTest(origin=origin), self.assertRaises(ValueError):
                verify_window(origin, frozenset({"a"}), [Route(origin, uuid4(), "a")])

    def test_rejects_missing_or_unexpected_targets(self):
        for observed in ([], self.probes("a", "a"), self.probes("a", "b", "foreign")):
            with self.subTest(observed=observed), self.assertRaises(ValueError):
                verify_window(self.origin, frozenset({"a", "b"}), observed)

    def test_rejects_direct_fallback_and_reused_evidence(self):
        route = self.probes("b")[0]
        for observed in ([Route("https://node.test", uuid4(), "b")], [route, route]):
            with self.subTest(observed=observed), self.assertRaises(ValueError):
                verify_window(self.origin, frozenset({"b"}), observed)
